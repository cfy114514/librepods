#ifndef AUTOSTARTMANAGER_HPP
#define AUTOSTARTMANAGER_HPP

#include <QCoreApplication>
#include <QDebug>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QObject>
#include <QSaveFile>
#include <QStandardPaths>

namespace Autostart
{
// A Nix Qt wrapper sets up the QML import paths before starting the hidden binary.
// Only consider its public launcher in the same package, never an unrelated PATH entry.
inline QString launcher(const QString &executable)
{
    const QFileInfo binary(executable);
    if (binary.fileName() == ".librepods-wrapped") {
        const QFileInfo wrapper(binary.dir(), "librepods");
        if (wrapper.isFile() && wrapper.isExecutable())
            return wrapper.filePath();
    }
    return executable;
}

inline QString command(const QString &path)
{
    // Exec has its own quoting rules. The desktop file reader also decodes
    // backslash escapes before the argument parser sees the string.
    if (!QDir::isAbsolutePath(path) || path.contains('\n') || path.contains('\r') || path.contains('='))
        return {};
    QString quoted = path;
    quoted.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("`", "\\`");
    quoted.replace("\\", "\\\\").replace("%", "%%");
    // GIO checks the executable before expanding %% field codes. For a
    // literal percent, put the path in argv instead of the executable slot.
    const QString prefix = path.contains('%') ? "/usr/bin/env " : "";
    return prefix + '"' + quoted + "\" --hide";
}
}

class AutoStartManager : public QObject
{
    Q_OBJECT
    Q_PROPERTY(bool autoStartEnabled READ autoStartEnabled WRITE setAutoStartEnabled NOTIFY autoStartEnabledChanged)

public:
    explicit AutoStartManager(QObject *parent = nullptr) : QObject(parent)
    {
        const auto config = QStandardPaths::writableLocation(QStandardPaths::ConfigLocation);
        if (config.isEmpty())
            return;
        const QDir dir(QDir(config).filePath("autostart"));
        QString name = QCoreApplication::applicationName();
        if (name == ".librepods-wrapped") {
            m_previous = dir.filePath(name + ".desktop");
            name = "librepods";
        }
        m_entry = dir.filePath(name + ".desktop");
    }

    bool autoStartEnabled() const
    {
        return !existingEntry().isEmpty();
    }

    void setAutoStartEnabled(bool enabled)
    {
        if (autoStartEnabled() == enabled)
            return;

        if (enabled) {
            if (!createEntry())
                qWarning() << "Could not create the LibrePods login entry";
        } else if (!QFile::remove(existingEntry())) {
            qWarning() << "Could not remove the LibrePods login entry";
        }

        // Re-evaluate the QML binding on failure so the switch follows the file.
        emit autoStartEnabledChanged(autoStartEnabled());
    }

signals:
    void autoStartEnabledChanged(bool enabled);

private:
    QString existingEntry() const
    {
        if (!m_entry.isEmpty() && QFileInfo(m_entry).isFile())
            return m_entry;
        if (!m_previous.isEmpty() && QFileInfo(m_previous).isFile())
            return m_previous;
        return {};
    }

    bool createEntry() const
    {
        const auto exec = Autostart::command(Autostart::launcher(QCoreApplication::applicationFilePath()));
        if (exec.isEmpty() || m_entry.isEmpty())
            return false;
        const QFileInfo entry(m_entry);
        if (entry.isSymLink() || !QDir().mkpath(entry.absolutePath()))
            return false;

        QSaveFile file(m_entry);
        if (!file.open(QIODevice::WriteOnly))
            return false;
        const auto content = QStringLiteral(
            "[Desktop Entry]\n"
            "Type=Application\n"
            "Name=LibrePods\n"
            "Exec=%1\n"
            "Icon=librepods\n"
            "X-GNOME-Autostart-enabled=true\n"
            "Terminal=false\n").arg(exec).toUtf8();
        return file.write(content) == content.size() && file.commit();
    }

    QString m_entry;
    QString m_previous;
};

#endif // AUTOSTARTMANAGER_HPP
