#ifndef PULSEAUDIOCONTROLLER_H
#define PULSEAUDIOCONTROLLER_H

#include <QObject>
#include <QStringList>
#include <optional>
#include <pulse/pulseaudio.h>

class PulseAudioController : public QObject
{
    Q_OBJECT

public:
    struct Card {
        QString name;
        QString activeProfile;
        QStringList availableProfiles;
        bool captureActive = false;
    };

    explicit PulseAudioController(QObject *parent = nullptr);
    ~PulseAudioController() override;

    bool initialize();
    virtual QString getDefaultSink();
    virtual std::optional<pa_cvolume> getSinkVolume(const QString &sinkName);
    virtual bool setSinkVolume(const QString &sinkName, const pa_cvolume &volume);
    virtual Card getCardForDevice(const QString &macAddress);
    virtual bool setCardProfile(const QString &cardName, const QString &profileName);

private:
    pa_threaded_mainloop *m_mainloop;
    pa_context *m_context;
    bool m_initialized;
    bool m_running = false;

    static void contextStateCallback(pa_context *c, void *userdata);
    bool waitForOperation(pa_operation *op);
};

#endif // PULSEAUDIOCONTROLLER_H
