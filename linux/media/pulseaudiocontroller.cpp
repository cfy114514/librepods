#include "pulseaudiocontroller.h"
#include "logger.h"

namespace {
struct WriteResult {
    pa_threaded_mainloop *mainloop;
    bool accepted = false;
};

void writeFinished(pa_context *, int success, void *userdata)
{
    auto *result = static_cast<WriteResult *>(userdata);
    result->accepted = success != 0;
    pa_threaded_mainloop_signal(result->mainloop, 0);
}
}

PulseAudioController::PulseAudioController(QObject *parent)
    : QObject(parent), m_mainloop(nullptr), m_context(nullptr), m_initialized(false)
{
}

PulseAudioController::~PulseAudioController()
{
    if (m_running)
        pa_threaded_mainloop_stop(m_mainloop);
    if (m_context)
    {
        pa_context_set_state_callback(m_context, nullptr, nullptr);
        pa_context_disconnect(m_context);
        pa_context_unref(m_context);
    }
    if (m_mainloop)
        pa_threaded_mainloop_free(m_mainloop);
}

bool PulseAudioController::initialize()
{
    m_mainloop = pa_threaded_mainloop_new();
    if (!m_mainloop)
    {
        LOG_ERROR("Failed to create PulseAudio mainloop");
        return false;
    }

    pa_mainloop_api *api = pa_threaded_mainloop_get_api(m_mainloop);
    m_context = pa_context_new(api, "LibrePods");
    if (!m_context)
    {
        LOG_ERROR("Failed to create PulseAudio context");
        return false;
    }

    pa_context_set_state_callback(m_context, contextStateCallback, this);
    
    if (pa_threaded_mainloop_start(m_mainloop) < 0)
    {
        LOG_ERROR("Failed to start PulseAudio mainloop");
        return false;
    }

    m_running = true;
    pa_threaded_mainloop_lock(m_mainloop);
    
    if (pa_context_connect(m_context, nullptr, PA_CONTEXT_NOFLAGS, nullptr) < 0)
    {
        LOG_ERROR("Failed to connect to PulseAudio");
        pa_threaded_mainloop_unlock(m_mainloop);
        return false;
    }

    // Wait for context to be ready
    while (pa_context_get_state(m_context) != PA_CONTEXT_READY)
    {
        if (!PA_CONTEXT_IS_GOOD(pa_context_get_state(m_context)))
        {
            LOG_ERROR("PulseAudio context failed");
            pa_threaded_mainloop_unlock(m_mainloop);
            return false;
        }
        pa_threaded_mainloop_wait(m_mainloop);
    }

    pa_threaded_mainloop_unlock(m_mainloop);
    m_initialized = true;
    LOG_INFO("PulseAudio controller initialized");
    return true;
}

void PulseAudioController::contextStateCallback(pa_context *c, void *userdata)
{
    PulseAudioController *controller = static_cast<PulseAudioController*>(userdata);
    pa_threaded_mainloop_signal(controller->m_mainloop, 0);
}

QString PulseAudioController::getDefaultSink()
{
    if (!m_initialized) return QString();

    struct CallbackData {
        QString sinkName;
        pa_threaded_mainloop *mainloop;
    } data;
    data.mainloop = m_mainloop;

    auto callback = [](pa_context *c, const pa_server_info *info, void *userdata) {
        CallbackData *d = static_cast<CallbackData*>(userdata);
        if (info && info->default_sink_name)
        {
            d->sinkName = QString::fromUtf8(info->default_sink_name);
        }
        pa_threaded_mainloop_signal(d->mainloop, 0);
    };

    pa_threaded_mainloop_lock(m_mainloop);
    pa_operation *op = pa_context_get_server_info(m_context, callback, &data);
    const bool done = waitForOperation(op);
    pa_threaded_mainloop_unlock(m_mainloop);

    return done ? data.sinkName : QString();
}

std::optional<pa_cvolume> PulseAudioController::getSinkVolume(const QString &sinkName)
{
    if (!m_initialized || sinkName.isEmpty()) return std::nullopt;

    struct CallbackData {
        pa_threaded_mainloop *mainloop;
        std::optional<pa_cvolume> volume;
    } data{m_mainloop, std::nullopt};

    auto callback = [](pa_context *, const pa_sink_info *info, int eol, void *userdata) {
        auto *d = static_cast<CallbackData *>(userdata);
        if (eol != 0) {
            // Negative eol means the sink disappeared or the request failed.
            if (eol < 0) d->volume.reset();
            pa_threaded_mainloop_signal(d->mainloop, 0);
        } else if (info && pa_cvolume_valid(&info->volume)) {
            d->volume = info->volume;
        }
    };

    pa_threaded_mainloop_lock(m_mainloop);
    auto *op = pa_context_get_sink_info_by_name(m_context, sinkName.toUtf8().constData(), callback, &data);
    const bool done = waitForOperation(op);
    pa_threaded_mainloop_unlock(m_mainloop);
    return done ? data.volume : std::nullopt;
}

bool PulseAudioController::setSinkVolume(const QString &sinkName, const pa_cvolume &volume)
{
    if (!m_initialized || sinkName.isEmpty() || !pa_cvolume_valid(&volume)) return false;

    WriteResult result{m_mainloop};
    pa_threaded_mainloop_lock(m_mainloop);
    auto *op = pa_context_set_sink_volume_by_name(m_context, sinkName.toUtf8().constData(), &volume,
                                                  writeFinished, &result);
    const bool done = waitForOperation(op);
    pa_threaded_mainloop_unlock(m_mainloop);
    return done && result.accepted;
}

bool PulseAudioController::setCardProfile(const QString &cardName, const QString &profileName)
{
    if (!m_initialized || cardName.isEmpty() || profileName.isEmpty()) return false;

    WriteResult result{m_mainloop};
    pa_threaded_mainloop_lock(m_mainloop);
    auto *op = pa_context_set_card_profile_by_name(m_context, cardName.toUtf8().constData(),
                                                   profileName.toUtf8().constData(), writeFinished, &result);
    const bool done = waitForOperation(op);
    pa_threaded_mainloop_unlock(m_mainloop);
    return done && result.accepted;
}

PulseAudioController::Card PulseAudioController::getCardForDevice(const QString &macAddress)
{
    if (!m_initialized || macAddress.isEmpty()) return {};

    struct CallbackData {
        pa_threaded_mainloop *mainloop;
        QString targetMac;
        Card card;
        uint32_t index = PA_INVALID_INDEX;
    } data{m_mainloop, macAddress, {}};

    auto callback = [](pa_context *, const pa_card_info *info, int eol, void *userdata) {
        auto *d = static_cast<CallbackData *>(userdata);
        if (eol != 0) {
            if (eol < 0) d->card = {};
            pa_threaded_mainloop_signal(d->mainloop, 0);
            return;
        }
        if (!info || !info->name) return;
        const auto name = QString::fromUtf8(info->name);
        if (!name.startsWith("bluez_card.") || !name.contains(d->targetMac, Qt::CaseInsensitive))
            return;

        Card card;
        card.name = name;
        if (info->active_profile2)
            card.activeProfile = QString::fromUtf8(info->active_profile2->name);
        else if (info->active_profile)
            card.activeProfile = QString::fromUtf8(info->active_profile->name);

        for (uint32_t i = 0; i < info->n_profiles; ++i) {
            if (info->profiles2) {
                const auto *profile = info->profiles2[i];
                if (profile && profile->available)
                    card.availableProfiles.append(QString::fromUtf8(profile->name));
            } else if (info->profiles) {
                card.availableProfiles.append(QString::fromUtf8(info->profiles[i].name));
            }
        }
        d->card = card;
        d->index = info->index;
    };

    auto sourceCallback = [](pa_context *, const pa_source_info *info, int eol, void *userdata) {
        auto *d = static_cast<CallbackData *>(userdata);
        if (eol != 0) {
            // A failed query should not interrupt a potential call.
            if (eol < 0) d->card.captureActive = true;
            pa_threaded_mainloop_signal(d->mainloop, 0);
        } else if (info && info->card == d->index && info->monitor_of_sink == PA_INVALID_INDEX &&
                   info->state == PA_SOURCE_RUNNING) {
            d->card.captureActive = true;
        }
    };

    pa_threaded_mainloop_lock(m_mainloop);
    auto *op = pa_context_get_card_info_list(m_context, callback, &data);
    const bool done = waitForOperation(op);
    const auto &profile = data.card.activeProfile;
    if (done && data.index != PA_INVALID_INDEX && profile != "off" && !profile.startsWith("a2dp")) {
        auto *sources = pa_context_get_source_info_list(m_context, sourceCallback, &data);
        if (!waitForOperation(sources))
            data.card.captureActive = true;
    }
    pa_threaded_mainloop_unlock(m_mainloop);
    return done ? data.card : Card{};
}

bool PulseAudioController::waitForOperation(pa_operation *op)
{
    if (!op) return false;
    while (pa_operation_get_state(op) == PA_OPERATION_RUNNING) {
        if (pa_context_get_state(m_context) != PA_CONTEXT_READY) {
            pa_operation_cancel(op);
            break;
        }
        pa_threaded_mainloop_wait(m_mainloop);
    }

    const bool done = pa_operation_get_state(op) == PA_OPERATION_DONE;
    pa_operation_unref(op);
    return done;
}
