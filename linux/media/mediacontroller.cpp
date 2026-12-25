#include "mediacontroller.h"
#include "logger.h"
#include "eardetection.hpp"
#include "playerstatuswatcher.h"
#include "airpods_packets.h"

#include <QDebug>
#include <utility>
#include <QRegularExpression>
#include <QDBusConnection>
#include <QDBusConnectionInterface>

MediaController::MediaController(QObject *parent) : QObject(parent) {
  m_pulseAudio = new PulseAudioController(this);
  if (!m_pulseAudio->initialize())
  {
    LOG_ERROR("Failed to initialize PulseAudio controller");
  }
}

MediaController::MediaController(PulseAudioController &audio, QObject *parent)
  : QObject(parent), m_pulseAudio(&audio)
{
}

MediaController::~MediaController()
{
  restoreConversationVolume();
}

void MediaController::handleEarDetection(EarDetection *earDetection)
{
  if (earDetectionBehavior == Disabled)
  {
    LOG_DEBUG("Ear detection is disabled, ignoring status");
    return;
  }

  bool primaryInEar = earDetection->isPrimaryInEar();
  bool secondaryInEar = earDetection->isSecondaryInEar();
  m_bothPodsOut = !primaryInEar && !secondaryInEar;

  LOG_DEBUG("Ear detection status: primaryInEar="
            << primaryInEar << ", secondaryInEar=" << secondaryInEar
            << ", isAirPodsActive=" << isActiveOutputDeviceAirPods());

  // First handle playback pausing based on selected behavior
  bool shouldPause = false;
  bool shouldResume = false;

  if (earDetectionBehavior == PauseWhenOneRemoved)
  {
    shouldPause = !primaryInEar || !secondaryInEar;
    shouldResume = primaryInEar && secondaryInEar;
  }
  else if (earDetectionBehavior == PauseWhenBothRemoved)
  {
    shouldPause = !primaryInEar && !secondaryInEar;
    shouldResume = primaryInEar || secondaryInEar;
  }

  if (shouldPause && isActiveOutputDeviceAirPods())
    pause();

  // Then handle device profile switching
  if (primaryInEar || secondaryInEar)
  {
    LOG_INFO("At least one AirPod is in ear");
    activateA2dpProfile();

    // Resume if conditions are met and we previously paused
    if (shouldResume && !pausedByAppServices.isEmpty() && isActiveOutputDeviceAirPods())
    {
      play();
    }
  }
  else
  {
    LOG_INFO("Both AirPods are out of ear");
    // WirePlumber persists "off" across reconnects. Pause playback above
    // and let BlueZ remove the sink on actual disconnection.
    stopProfileRetry();
    restoreConversationVolume();
  }
}

void MediaController::setEarDetectionBehavior(EarDetectionBehavior behavior)
{
  earDetectionBehavior = behavior;
  if (behavior == Disabled)
    m_bothPodsOut = false;
  LOG_INFO("Set ear detection behavior to: " << behavior);
}

void MediaController::followMediaChanges() {
  playerStatusWatcher = new PlayerStatusWatcher("", this);
  connect(playerStatusWatcher, &PlayerStatusWatcher::playbackStatusChanged,
          this, [this](const QString &status)
          {
            LOG_DEBUG("Playback status changed: " << status);
            MediaState state = mediaStateFromPlayerctlOutput(status);
            emit mediaStateChanged(state);
          });
}

QString MediaController::activeAirPodsSink()
{
  if (connectedDeviceMacAddress.isEmpty())
    return {};
  const auto sink = m_pulseAudio->getDefaultSink();
  if ((sink.startsWith("bluez_output.") || sink.startsWith("bluez_sink.")) &&
      sink.contains(connectedDeviceMacAddress, Qt::CaseInsensitive))
    return sink;
  return {};
}

bool MediaController::isActiveOutputDeviceAirPods()
{
  return !activeAirPodsSink().isEmpty();
}

void MediaController::handleConversationalAwareness(const QByteArray &data)
{
  const auto &header = AirPodsPackets::ConversationalAwareness::DATA_HEADER;
  if (data.size() != header.size() + 1 || !data.startsWith(header))
    return;

  switch (quint8(data.back())) {
  case 0x01:
  case 0x02: {
    if (m_conversation)
      return;
    const auto sink = activeAirPodsSink();
    if (sink.isEmpty())
      return;
    const auto original = m_pulseAudio->getSinkVolume(sink);
    if (!original)
      return;
    auto lowered = *original;
    for (int channel = 0; channel < lowered.channels; ++channel)
      lowered.values[channel] /= 5;
    if (pa_cvolume_equal(&lowered, &*original) || !m_pulseAudio->setSinkVolume(sink, lowered))
      return;
    // Bluetooth absolute volume may round to a hardware step. Record the
    // accepted setting so the eventual restore can distinguish a user change.
    const auto applied = m_pulseAudio->getSinkVolume(sink);
    m_conversation = ConversationVolume{sink, *original, applied.value_or(lowered)};
    break;
  }
  case 0x03:
  case 0x08:
  case 0x09:
    restoreConversationVolume();
    break;
  default:
    break;
  }
}

void MediaController::restoreConversationVolume()
{
  if (!m_conversation)
    return;
  // Only restore the sink we actually lowered. Leave manual changes alone.
  const auto &saved = *m_conversation;
  const auto current = m_pulseAudio->getSinkVolume(saved.sink);
  if (!current)
    return;
  if (pa_cvolume_equal(&*current, &saved.lowered) &&
      !m_pulseAudio->setSinkVolume(saved.sink, saved.original))
    return; // A later normal-volume notification can retry a transient failure.
  m_conversation.reset();
}

void MediaController::setPreferredCodec(const QString &codec)
{
  if (codec == "aac" || codec == "sbc_xq" || codec == "sbc") {
    m_preferredProfile = "a2dp-sink-" + codec;
  } else {
    if (!codec.isEmpty() && codec != "auto")
      LOG_WARN("Unknown preferred audio codec, using automatic negotiation");
    m_preferredProfile.clear();
  }
}

void MediaController::activateA2dpProfile()
{
  if (connectedDeviceMacAddress.isEmpty() || m_bothPodsOut)
    return;
  const auto card = m_pulseAudio->getCardForDevice(connectedDeviceMacAddress);
  if (card.name.isEmpty()) {
    retryA2dpProfile(true);
    return;
  }
  if (card.captureActive) {
    stopProfileRetry();
    return;
  }

  // Do not tear down PipeWire's negotiated stream on every in-ear update.
  QString target;
  if (!m_preferredProfile.isEmpty() && card.availableProfiles.contains(m_preferredProfile)) {
    target = m_preferredProfile;
  } else {
    if (card.activeProfile.startsWith("a2dp-sink") || card.activeProfile.startsWith("a2dp_sink")) {
      stopProfileRetry();
      return;
    }
    for (const auto &profile : {"a2dp-sink", "a2dp-sink-sbc_xq", "a2dp-sink-sbc", "a2dp_sink"}) {
      if (card.availableProfiles.contains(profile)) {
        target = profile;
        break;
      }
    }
  }
  if (target.isEmpty()) {
    retryA2dpProfile(false);
    return;
  }

  if (target != card.activeProfile) {
    restoreConversationVolume();
    if (!m_pulseAudio->setCardProfile(card.name, target)) {
      retryA2dpProfile(false);
      return;
    }
  }
  stopProfileRetry();
}

void MediaController::retryA2dpProfile(bool missingCard)
{
  // BlueZ may announce the accessory several seconds before WirePlumber
  // creates its card or lists A2DP. Keep one bounded retry loop per device.
  if (!m_profileRetry) {
    m_profileRetry = new QTimer(this);
    connect(m_profileRetry, &QTimer::timeout, this, [this]() {
      ++m_profileRetries;
      activateA2dpProfile();
    });
  }
  if (m_profileRetries >= 30) {
    stopProfileRetry();
    LOG_WARN("AirPods A2DP profile is still unavailable");
    return;
  }
  if (!m_profileRetry->isActive())
    m_profileRetry->start(1000);

  if (missingCard && !m_transportRequested && m_profileRetries >= 3) {
    m_transportRequested = true;
    emit a2dpTransportMissing();
  }
}

void MediaController::stopProfileRetry()
{
  if (m_profileRetry)
    m_profileRetry->stop();
  m_profileRetries = 0;
}

void MediaController::setConnectedDeviceMacAddress(const QString &macAddress)
{
  static const QRegularExpression address("^[0-9A-F]{2}(_[0-9A-F]{2}){5}$");
  auto normalized = macAddress.toUpper().replace(':', '_');
  if (!address.match(normalized).hasMatch())
    normalized.clear();
  if (connectedDeviceMacAddress == normalized)
    return;
  restoreConversationVolume();
  m_conversation.reset();
  pausedByAppServices.clear();
  m_bothPodsOut = false;
  m_transportRequested = false;
  stopProfileRetry();
  connectedDeviceMacAddress = normalized;
}

MediaController::MediaState MediaController::mediaStateFromPlayerctlOutput(
    const QString &output) const {
  if (output == "Playing") {
    return MediaState::Playing;
  } else if (output == "Paused") {
    return MediaState::Paused;
  } else {
    return MediaState::Stopped;
  }
}

namespace {
bool sendPlayerCommand(const QString &service, const QString &method)
{
  auto message = QDBusMessage::createMethodCall(service, "/org/mpris/MediaPlayer2",
                                                 "org.mpris.MediaPlayer2.Player", method);
  message.setAutoStartService(false);
  const auto reply = QDBusConnection::sessionBus().call(message, QDBus::Block, 750);
  if (reply.type() == QDBusMessage::ReplyMessage)
    return true;
  LOG_WARN("Player command failed: " << method << reply.errorMessage());
  return false;
}
}

void MediaController::play()
{
  for (const auto &service : std::as_const(pausedByAppServices)) {
    if (PlayerStatusWatcher::getCurrentPlaybackStatus(service) == "Paused")
      sendPlayerCommand(service, "Play");
  }
  pausedByAppServices.clear();
}

void MediaController::pause()
{
  const auto bus = QDBusConnection::sessionBus();
  if (!bus.interface())
    return;
  const auto services = bus.interface()->registeredServiceNames().value();
  for (const auto &service : services) {
    if (!service.startsWith("org.mpris.MediaPlayer2."))
      continue;
    if (PlayerStatusWatcher::getCurrentPlaybackStatus(service) == "Playing" &&
        sendPlayerCommand(service, "Pause") && !pausedByAppServices.contains(service))
      pausedByAppServices.append(service);
  }
}
