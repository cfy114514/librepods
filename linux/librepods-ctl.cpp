#include "localcontrol.hpp"
#include "panelclient.hpp"
#include <QCoreApplication>
#include <QTextStream>

int main(int argc, char *argv[])
{
    QCoreApplication app(argc, argv);
    if (argc >= 2 && QByteArray(argv[1]) == "status")
        return Panel::runStatus(app.arguments().mid(2));
    QByteArray command;
    if (argc >= 2 && QByteArray(argv[1]) == "noise:cycle")
        command = LocalControl::cycleRequest(app.arguments().mid(2));
    else if (argc == 2 && (QByteArray(argv[1]) == "show" || QByteArray(argv[1]) == "connect"
                           || QByteArray(argv[1]) == "disconnect" || LocalControl::noiseMode(argv[1]) >= 0))
        command = argv[1];
    if (command.isEmpty()) {
        QTextStream(stderr) << "Usage: librepods-ctl <command> [modes...]\n"
                            << "Commands:\n"
                            << "  show                Open the LibrePods window\n"
                            << "  status              Battery levels [--json | --waybar] [--watch]\n"
                            << "  connect             Connect the only available paired headphones\n"
                            << "  disconnect          Disconnect the only connected headphones\n"
                            << "  noise:off           Disable noise control\n"
                            << "  noise:anc           Enable Active Noise Cancellation\n"
                            << "  noise:transparency  Enable Transparency mode\n"
                            << "  noise:adaptive      Enable Adaptive mode\n"
                            << "  noise:cycle         Cycle between anc and transparency\n"
                            << "                      Or list 2-4 distinct modes in order, e.g. noise:cycle anc off transparency\n";
        return 1;
    }

    switch (LocalControl::send(LocalControl::endpoint(), command == "show" ? QByteArray("reopen") : command)) {
    case LocalControl::Reply::Accepted:
        return 0;
    case LocalControl::Reply::Rejected:
        if (command == "show")
            QTextStream(stderr) << "LibrePods could not reopen the window.\n";
        else if (command == "connect" || command == "disconnect")
            QTextStream(stderr) << "Request not queued. Check Bluetooth and pairing, or choose a pair in the tray.\n";
        else if (LocalControl::isCycle(command))
            QTextStream(stderr) << "Check the connection, wait for a mode report and choose at least two supported modes.\n";
        else
            QTextStream(stderr) << "LibrePods could not queue the command. Check your AirPods connection.\n";
        break;
    case LocalControl::Reply::NoResponse:
        QTextStream(stderr) << "No response from LibrePods. Check that the desktop app is running.\n";
        break;
    }
    return 1;
}
