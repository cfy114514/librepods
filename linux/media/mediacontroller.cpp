#include "mediacontroller.h"
#include "logger.h"
#include "eardetection.hpp"
#include "playerstatuswatcher.h"
#include "airpods_packets.h"

#include <QDebug>
#include <utility>
#include <QRegularExpression>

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
  if (earDetectionBehavior == Disabled || connectedDeviceMacAddress.isEmpty())
    return;

  // The first report describes the state at connection, not an insertion.
  // A primary/secondary role swap also leaves the number worn unchanged.
  const int worn = int(earDetection->isPrimaryInEar()) + int(earDetection->isSecondaryInEar());
  const auto previous = std::exchange(m_wornCount, worn);
  if (previous == worn)
    return;

  const int required = earDetectionBehavior == PauseWhenOneRemoved ? 2 : 1;
  if (previous && worn < *previous && worn < required) {
    if (isActiveOutputDeviceAirPods()) {
      followMediaChanges();
      playerStatusWatcher->pausePlaying();
    } else {
      cancelResume();
    }
  }

  if (!worn) {
    // Block delayed profile requests even if the first report has both out.
    stopProfileRetry();
    restoreConversationVolume();
    return;
  }
  if (!previous || worn < *previous)
    return;

  activateA2dpProfile();
  if (*previous < required && worn >= required && playerStatusWatcher)
    playerStatusWatcher->resumePaused();
}

void MediaController::setEarDetectionBehavior(EarDetectionBehavior behavior)
{
  if (behavior == earDetectionBehavior)
    return;
  cancelResume();
  earDetectionBehavior = behavior;
  if (behavior == Disabled)
    m_wornCount.reset();
  LOG_INFO("Set ear detection behavior to: " << behavior);
}

void MediaController::cancelResume()
{
  if (playerStatusWatcher)
    playerStatusWatcher->cancelResume();
}

void MediaController::followMediaChanges() {
  if (playerStatusWatcher)
    return;
  playerStatusWatcher = new PlayerStatusWatcher([this] { return isActiveOutputDeviceAirPods(); }, this);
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
  const auto level = AirPodsPackets::ConversationalAwareness::parseLevel(data);
  if (!level)
    return;

  switch (*level) {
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
  case 0x00:
  case 0x03:
  case 0x06:
  case 0x07:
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
  if (!m_manageAudioProfile || connectedDeviceMacAddress.isEmpty() || m_wornCount == 0)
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

void MediaController::setConnectedDeviceMacAddress(const QString &macAddress, bool manageAudioProfile)
{
  static const QRegularExpression address("^[0-9A-F]{2}(_[0-9A-F]{2}){5}$");
  auto normalized = macAddress.toUpper().replace(':', '_');
  if (!address.match(normalized).hasMatch())
    normalized.clear();
  if (connectedDeviceMacAddress == normalized && m_manageAudioProfile == manageAudioProfile)
    return;
  restoreConversationVolume();
  m_conversation.reset();
  cancelResume();
  m_wornCount.reset();
  m_transportRequested = false;
  stopProfileRetry();
  connectedDeviceMacAddress = normalized;
  m_manageAudioProfile = manageAudioProfile;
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
