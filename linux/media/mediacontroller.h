#ifndef MEDIACONTROLLER_H
#define MEDIACONTROLLER_H

#include <QObject>
#include <QTimer>
#include <optional>
#include "pulseaudiocontroller.h"

class EarDetection;
class PlayerStatusWatcher;

class MediaController : public QObject
{
  Q_OBJECT
public:
  enum MediaState
  {
    Playing,
    Paused,
    Stopped
  };
  Q_ENUM(MediaState)
  enum EarDetectionBehavior
  {
    PauseWhenOneRemoved,
    PauseWhenBothRemoved,
    Disabled
  };
  Q_ENUM(EarDetectionBehavior)

  explicit MediaController(QObject *parent = nullptr);
  explicit MediaController(PulseAudioController &audio, QObject *parent = nullptr);
  ~MediaController() override;

  void handleEarDetection(EarDetection*);
  void followMediaChanges();
  bool isActiveOutputDeviceAirPods();
  void handleConversationalAwareness(const QByteArray &data);
  void restoreConversationVolume();
  void setPreferredCodec(const QString &codec);
  void activateA2dpProfile();
  void setConnectedDeviceMacAddress(const QString &macAddress, bool manageAudioProfile = true);

  void setEarDetectionBehavior(EarDetectionBehavior behavior);
  inline EarDetectionBehavior getEarDetectionBehavior() const { return earDetectionBehavior; }

Q_SIGNALS:
  void mediaStateChanged(MediaState state);
  void a2dpTransportMissing();

private:
  MediaState mediaStateFromPlayerctlOutput(const QString &output) const;
  QString activeAirPodsSink();
  void retryA2dpProfile(bool missingCard);
  void stopProfileRetry();

  void cancelResume();

  struct ConversationVolume {
    QString sink;
    pa_cvolume original;
    pa_cvolume lowered;
  };
  std::optional<ConversationVolume> m_conversation;
  QString connectedDeviceMacAddress;
  bool m_manageAudioProfile = true;
  EarDetectionBehavior earDetectionBehavior = PauseWhenOneRemoved;
  QString m_preferredProfile;
  std::optional<int> m_wornCount;
  bool m_transportRequested = false;
  QTimer *m_profileRetry = nullptr;
  int m_profileRetries = 0;
  PlayerStatusWatcher *playerStatusWatcher = nullptr;
  PulseAudioController *m_pulseAudio = nullptr;
};

#endif // MEDIACONTROLLER_H
