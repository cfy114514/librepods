#include "localcontrol.hpp"
#include <QCoreApplication>
#include <QTextStream>

int main(int argc, char *argv[])
{
    QCoreApplication app(argc, argv);
    const QByteArray command = argc == 2 ? argv[1] : "";
    if (command != "show" && LocalControl::noiseMode(command) < 0) {
        QTextStream(stderr) << "Usage: librepods-ctl <command>\n"
                            << "Commands:\n"
                            << "  show                Open the LibrePods window\n"
                            << "  noise:off           Disable noise control\n"
                            << "  noise:anc           Enable Active Noise Cancellation\n"
                            << "  noise:transparency  Enable Transparency mode\n"
                            << "  noise:adaptive      Enable Adaptive mode\n";
        return 1;
    }

    switch (LocalControl::send(LocalControl::endpoint(), command == "show" ? QByteArray("reopen") : command)) {
    case LocalControl::Reply::Accepted:
        return 0;
    case LocalControl::Reply::Rejected:
        if (command == "show")
            QTextStream(stderr) << "LibrePods could not reopen the window.\n";
        else
            QTextStream(stderr) << "LibrePods could not queue the command. Check your AirPods connection.\n";
        break;
    case LocalControl::Reply::NoResponse:
        QTextStream(stderr) << "No response from LibrePods. Check that the desktop app is running.\n";
        break;
    }
    return 1;
}
