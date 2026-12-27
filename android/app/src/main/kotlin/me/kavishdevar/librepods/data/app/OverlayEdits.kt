package me.kavishdevar.librepods.data.app

/** Limit both edits and Reset to the fields exposed by the active page.
 * Compact and expanded islands share one screen position. */
internal fun ProximityCardSettings.withCardAppearance(source: ProximityCardSettings) = copy(
    backgroundAlpha = source.backgroundAlpha,
    showCloseButton = source.showCloseButton,
    showConnectButton = source.showConnectButton,
    useVideo = source.useVideo,
    requireBothBudsInCase = source.requireBothBudsInCase,
    borderWidth = source.borderWidth,
    borderRadius = source.borderRadius,
    useMaterialStyle = source.useMaterialStyle
)

internal fun ProximityCardSettings.withCardGeometry(source: ProximityCardSettings) = copy(
    width = source.width,
    height = source.height,
    offsetY = source.offsetY,
    centerOnTablet = source.centerOnTablet
)

internal fun IslandSettings.withCompactAppearance(source: IslandSettings) = copy(
    compactBackgroundAlpha = source.compactBackgroundAlpha,
    compactUseMonochrome = source.compactUseMonochrome,
    compactOpenAppOnTap = source.compactOpenAppOnTap,
    keepCompactVisible = source.keepCompactVisible,
    compactBatteryStyle = source.compactBatteryStyle,
    compactBorderWidth = source.compactBorderWidth,
    compactBorderRadius = source.compactBorderRadius
)

internal fun IslandSettings.withCompactGeometry(source: IslandSettings) = copy(
    autoSizeCompact = source.autoSizeCompact,
    compactHeight = source.compactHeight,
    compactWidth = source.compactWidth,
    offsetX = source.offsetX,
    offsetY = source.offsetY
)

internal fun IslandSettings.withExpandedAppearance(source: IslandSettings) = copy(
    expandedBackgroundAlpha = source.expandedBackgroundAlpha,
    expandedUseMonochrome = source.expandedUseMonochrome,
    expandedOpenAppOnTap = source.expandedOpenAppOnTap,
    showListeningModeControl = source.showListeningModeControl,
    expandedBatteryStyle = source.expandedBatteryStyle,
    expandedBorderWidth = source.expandedBorderWidth,
    expandedBorderRadius = source.expandedBorderRadius,
    fontSize = source.fontSize
)

internal fun IslandSettings.withExpandedGeometry(source: IslandSettings) = copy(
    autoSizeExpanded = source.autoSizeExpanded,
    expandedHeight = source.expandedHeight,
    expandedWidth = source.expandedWidth,
    offsetX = source.offsetX,
    offsetY = source.offsetY
)
