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
    }
    return false;
}

}
