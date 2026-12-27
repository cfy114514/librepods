#pragma once

#include <QLocale>
#include <QStringList>
#include <QTranslator>

namespace Translations {

// Preserve external translation overrides and support standalone binaries.
inline bool load(QTranslator &translator, const QLocale &locale, QStringList paths = {})
{
    paths.append(QStringLiteral(":/i18n"));
    for (const QString &path : paths) {
        if (translator.load(locale, QStringLiteral("librepods"), QStringLiteral("_"), path))
            return true;
        // The bundled Chinese catalogs are named by territory. Qt's fallback
        // list for e.g. zh_HK ends at zh_Hant/zh, without trying zh_TW.
        if (locale.language() == QLocale::Chinese) {
            const auto fallback = locale.script() == QLocale::TraditionalHanScript
                ? QStringLiteral("librepods_zh_TW") : QStringLiteral("librepods_zh_CN");
            if (translator.load(fallback, path))
                return true;
        }
    }
    return false;
}

}
