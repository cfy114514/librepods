cmake_minimum_required(VERSION 3.16)

project(linux VERSION 0.1 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(Qt6 REQUIRED COMPONENTS Quick QuickControls2 Widgets Bluetooth DBus Network LinguistTools)
find_package(OpenSSL REQUIRED COMPONENTS Crypto)
find_package(PkgConfig REQUIRED)
pkg_check_modules(PULSEAUDIO REQUIRED libpulse)

qt_standard_project_setup()

# Translation files
set(TS_FILES
    translations/librepods_it_IT.ts
    translations/librepods_ko_KR.ts
    translations/librepods_tr.ts
    translations/librepods_zh_CN.ts
    translations/librepods_zh_TW.ts
)

qt_add_executable(librepods
    main.cpp
    logger.h
    media/mediacontroller.cpp
    media/mediacontroller.h
    media/pulseaudiocontroller.cpp
    media/pulseaudiocontroller.h
    airpods_packets.h
    trayiconmanager.cpp
    trayiconmanager.h
    enums.h
    battery.hpp
    batteryhistory.hpp
    batteryprovider.hpp
    panelbattery.hpp
    panelprotocol.hpp
    bluetoothattempt.hpp
    BluetoothMonitor.cpp
    BluetoothMonitor.h
    connectedaccessory.hpp
    accessorycontrols.hpp
    autostartmanager.hpp
    BasicControlCommand.hpp
    deviceinfo.hpp
    ble/bleutils.cpp
    ble/bleutils.h
    ble/blemanager.cpp
    ble/blemanager.h
    thirdparty/QR-Code-generator/qrcodegen.cpp
    thirdparty/QR-Code-generator/qrcodegen.hpp
    QRCodeImageProvider.hpp
    eardetection.hpp
    media/playerstatuswatcher.cpp
    media/playerstatuswatcher.h
    systemsleepmonitor.hpp
)

set(DESKTOP_QML
    Main.qml
    BatteryIndicator.qml
    BatteryHistoryCard.qml
    SegmentedControl.qml
    PodColumn.qml
    Icon.qml
    KeysQRDialog.qml
)

set(DESKTOP_ICONS
    assets/airpods.png
    assets/pod.png
    assets/pod_case.png
    assets/pod3.png
    assets/pod3_case.png
    assets/pod4_case.png
    assets/podpro.png
    assets/podpro_case.png
    assets/podmax.png
    assets/fonts/SF-Symbols-6.ttf
)

qt_add_qml_module(librepods
    URI linux
    RESOURCE_PREFIX "/"
    VERSION 1.0
    QML_FILES ${DESKTOP_QML}
)
qt_add_resources(librepods "resources" PREFIX "/icons" FILES ${DESKTOP_ICONS})

target_link_libraries(librepods
    PRIVATE Qt6::Quick Qt6::QuickControls2 Qt6::Widgets Qt6::Bluetooth Qt6::DBus Qt6::Network OpenSSL::Crypto ${PULSEAUDIO_LIBRARIES}
)

include(GNUInstallDirs)
qt_add_executable(librepods-ctl
    librepods-ctl.cpp
    panelclient.cpp panelclient.hpp panelprotocol.hpp
)
target_link_libraries(librepods-ctl
    PRIVATE Qt6::Core Qt6::Network Qt6::DBus
)
install(TARGETS librepods-ctl
    RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR}
)

target_include_directories(librepods PRIVATE ${PULSEAUDIO_INCLUDE_DIRS})

install(TARGETS librepods
    BUNDLE DESTINATION .
    LIBRARY DESTINATION ${CMAKE_INSTALL_LIBDIR}
    RUNTIME DESTINATION ${CMAKE_INSTALL_BINDIR}
)
install(FILES assets/me.kavishdevar.librepods.desktop
    DESTINATION "${CMAKE_INSTALL_DATAROOTDIR}/applications")
install(FILES assets/librepods.svg
    DESTINATION "${CMAKE_INSTALL_DATAROOTDIR}/icons/hicolor/scalable/apps")
install(FILES examples/LibrePods.qml examples/waybar.jsonc
    DESTINATION "${CMAKE_INSTALL_DATADIR}/librepods/examples")

# Translation support
qt_add_translations(librepods
    TS_FILES ${TS_FILES}
    QM_FILES_OUTPUT_VARIABLE QM_FILES
)

# Standalone CI artifacts don't ship an installation prefix.
function(bundle_translations target)
    qt_add_resources(${target} "${target}_translations"
        PREFIX "/i18n"
        BASE "${CMAKE_CURRENT_BINARY_DIR}"
        FILES ${QM_FILES}
    )
endfunction()
bundle_translations(librepods)

# Install translation files
install(FILES ${QM_FILES}
    DESTINATION "${CMAKE_INSTALL_DATAROOTDIR}/librepods/translations")

include(CTest)
if(BUILD_TESTING)
    find_package(Qt6 REQUIRED COMPONENTS Test)
    add_executable(autostart-test tests/autostart_test.cpp autostartmanager.hpp)
    target_include_directories(autostart-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(autostart-test PRIVATE Qt6::Core Qt6::Test)
    add_test(NAME autostart COMMAND autostart-test)

    add_executable(translations-test tests/translations_test.cpp)
    target_include_directories(translations-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(translations-test PRIVATE Qt6::Core Qt6::Test)
    bundle_translations(translations-test)
    add_test(NAME translations COMMAND translations-test)

    add_executable(tray-icon-test
        tests/trayicon_test.cpp
        trayiconmanager.cpp trayiconmanager.h
        enums.h battery.hpp deviceinfo.hpp eardetection.hpp accessorycontrols.hpp
    )
    target_include_directories(tray-icon-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(tray-icon-test PRIVATE Qt6::Widgets Qt6::Test)
    qt_add_resources(tray-icon-test "tray_icons" PREFIX "/icons" FILES assets/airpods.png)
    add_test(NAME tray-icon COMMAND tray-icon-test)
    set_tests_properties(tray-icon PROPERTIES ENVIRONMENT "QT_QPA_PLATFORM=offscreen")

    add_executable(bluetooth-attempt-test tests/bluetoothattempt_test.cpp accessorycontrols.hpp)
    target_include_directories(bluetooth-attempt-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(bluetooth-attempt-test PRIVATE Qt6::Core Qt6::Test)
    add_test(NAME bluetooth-attempt COMMAND bluetooth-attempt-test)

    find_program(DBUS_RUN_SESSION dbus-run-session)
    if(DBUS_RUN_SESSION)
        add_executable(bluetooth-monitor-test tests/bluetoothmonitor_test.cpp tests/fakebluez.hpp
            BluetoothMonitor.cpp batteryprovider.hpp accessorycontrols.hpp)
        target_include_directories(bluetooth-monitor-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
        target_link_libraries(bluetooth-monitor-test PRIVATE Qt6::Core Qt6::DBus Qt6::Test)
        add_test(NAME bluetooth-monitor COMMAND ${DBUS_RUN_SESSION} -- $<TARGET_FILE:bluetooth-monitor-test>)

        add_executable(panel-test tests/panel_test.cpp panelbattery.hpp battery.hpp enums.h)
        target_include_directories(panel-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
        target_link_libraries(panel-test PRIVATE Qt6::Core Qt6::DBus Qt6::Test)
        add_dependencies(panel-test librepods-ctl)
        add_test(NAME panel COMMAND ${DBUS_RUN_SESSION} -- $<TARGET_FILE:panel-test>)
        set_tests_properties(panel PROPERTIES ENVIRONMENT "LIBREPODS_PRIVATE_TEST_BUS=1")
    endif()

    add_executable(accessory-test
        tests/accessory_test.cpp
        ble/blemanager.cpp
        ble/bleutils.cpp
        battery.hpp
        deviceinfo.hpp
        eardetection.hpp
        enums.h
    )
    target_include_directories(accessory-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_compile_definitions(accessory-test PRIVATE OPENSSL_NO_DEPRECATED)
    target_link_libraries(accessory-test PRIVATE Qt6::Core Qt6::Bluetooth Qt6::Test OpenSSL::Crypto)
    add_test(NAME accessory COMMAND accessory-test)

    add_executable(battery-history-test
        tests/batteryhistory_test.cpp
        batteryhistory.hpp
        battery.hpp
        deviceinfo.hpp
        eardetection.hpp
        enums.h
    )
    target_include_directories(battery-history-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(battery-history-test PRIVATE Qt6::Core Qt6::Test)
    add_test(NAME battery-history COMMAND battery-history-test)

    add_executable(media-controller-test
        tests/mediacontroller_test.cpp
        media/mediacontroller.cpp
        media/pulseaudiocontroller.cpp
        media/playerstatuswatcher.cpp
        eardetection.hpp
        enums.h
    )
    target_include_directories(media-controller-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${PULSEAUDIO_INCLUDE_DIRS})
    target_link_libraries(media-controller-test PRIVATE Qt6::Core Qt6::DBus Qt6::Test ${PULSEAUDIO_LIBRARIES})
    if(DBUS_RUN_SESSION)
        add_test(NAME media-controller COMMAND ${DBUS_RUN_SESSION} -- $<TARGET_FILE:media-controller-test>)
        set_tests_properties(media-controller PROPERTIES ENVIRONMENT "LIBREPODS_PRIVATE_TEST_BUS=1")
    else()
        add_test(NAME media-controller COMMAND media-controller-test)
    endif()

    add_executable(local-control-test tests/localcontrol_test.cpp)
    target_include_directories(local-control-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(local-control-test PRIVATE Qt6::Core Qt6::Network Qt6::Test)
    add_dependencies(local-control-test librepods-ctl)
    add_test(NAME local-control COMMAND local-control-test)

    option(LIBREPODS_TEST_WINDOW "Launch the desktop client with the Qt Quick runtime modules" OFF)
    if(LIBREPODS_TEST_WINDOW)
        if(NOT DBUS_RUN_SESSION)
            message(FATAL_ERROR "The desktop window test needs dbus-run-session")
        endif()
        add_executable(window-test tests/window_test.cpp tests/fakebluez.hpp)
        target_include_directories(window-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
        target_link_libraries(window-test PRIVATE Qt6::Core Qt6::DBus Qt6::Test)
        add_dependencies(window-test librepods librepods-ctl)
        add_test(NAME window COMMAND ${DBUS_RUN_SESSION} -- $<TARGET_FILE:window-test>)
        set_tests_properties(window PROPERTIES ENVIRONMENT "LIBREPODS_PRIVATE_TEST_BUS=1")

        add_executable(desktop-test
            tests/desktop_test.cpp
            accessorycontrols.hpp
            batteryhistory.hpp
            battery.hpp
            deviceinfo.hpp
            eardetection.hpp
            enums.h
        )
        target_include_directories(desktop-test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
        target_link_libraries(desktop-test PRIVATE Qt6::Quick Qt6::QuickControls2 Qt6::Test)
        qt_add_resources(desktop-test "desktop_views" PREFIX "/linux" FILES ${DESKTOP_QML})
        qt_add_resources(desktop-test "desktop_icons" PREFIX "/icons" FILES ${DESKTOP_ICONS})
        bundle_translations(desktop-test)
        add_test(NAME desktop COMMAND desktop-test)
        set_tests_properties(desktop PROPERTIES ENVIRONMENT
            "QT_QPA_PLATFORM=offscreen;QT_QUICK_BACKEND=software;QT_QUICK_CONTROLS_STYLE=Basic")
        add_test(NAME desktop-dark COMMAND desktop-test)
        set_tests_properties(desktop-dark PROPERTIES ENVIRONMENT
            "QT_QPA_PLATFORM=offscreen;QT_QUICK_BACKEND=software;QT_QUICK_CONTROLS_STYLE=Material;QT_QUICK_CONTROLS_MATERIAL_THEME=Dark;LIBREPODS_TEST_IMAGE_DIR=")
    endif()
endif()
