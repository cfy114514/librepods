package me.kavishdevar.librepods.presentation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

object MaterialIcons {
    private fun icon(name: String, pathData: String) = lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(pathData),
                fill = SolidColor(Color.Black),
                strokeLineWidth = 1f,
                strokeLineCap = StrokeCap.Butt,
                strokeLineJoin = StrokeJoin.Bevel,
                strokeLineMiter = 1f,
                pathFillType = PathFillType.NonZero
            )
            .build()
    }

    val notifications by icon(
        "notifications",
        """
            M4 19 V17 H6 V10 Q6 7.93 7.25 6.31 T10.5 4.2 V3.5 q0 -0.63 0.44 -1.06 T12 2 t1.06 0.44
            T13.5 3.5 V4.2 q2 0.5 3.25 2.11 T18 10 v7 h2 v2 H4 Z
            m8 -7.5 Z
            M12 22 q-0.82 0 -1.41 -0.59 T10 20 h4 q0 0.82 -0.59 1.41 T12 22 Z
            M8 17 h8 V10 Q16 8.35 14.83 7.18 T12 6 T9.18 7.18 T8 10 v7 Z
        """
    )

    val headset_off by icon(
        "headset_off",
        """
            M21 18.15 l-2 -2 V14 H16.85 l-2 -2 H19 V11 Q19 8.05 16.95 6.02 T12 4 Q10.9 4 9.91 4.31
            T8.1 5.2 L6.65 3.8 Q7.78 2.92 9.14 2.46 T12 2 q1.85 0 3.49 0.7 t2.86 1.93 t1.94 2.86
            T21 11 v7.15 Z
            M12 23 V21 h6.18 l-1 -1 H15 V17.83 L5.53 8.35 Q5.3 8.95 5.15 9.64 T5 11 v1 H9 v8 H5
            Q4.18 20 3.59 19.41 T3 18 V11 Q3 9.88 3.26 8.82 t0.76 -2 L0.68 3.5 L2.1 2.1 L21.88 21.9
            V23 H12 Z
            M5 18 H7 V14 H5 v4 Z
            M5 14 H7 H5 Z
            m11.85 0 H19 H16.85 Z
        """
    )

    val pause by icon(
        "pause",
        """
            M13 19 V5 h6 V19 H13 Z
            M5 19 V5 h6 V19 H5 Z
            M15 17 h2 V7 H15 V17 Z
            M7 17 H9 V7 H7 V17 Z
            M7 7 V17 V7 Z
            m8 0 V17 V7 Z
        """
    )

    val bluetooth by icon(
        "bluetooth",
        """
            M11 22 V14.4 L6.4 19 L5 17.6 L10.6 12 L5 6.4 L6.4 5 L11 9.6 V2 h1 l5.7 5.7 L13.4 12
            l4.3 4.3 L12 22 H11 Z
            M13 9.6 L14.9 7.7 L13 5.85 V9.6 Z
            m0 8.55 L14.9 16.3 L13 14.4 v3.75 Z
        """
    )

    val bluetooth_searching by icon(
        "bluetooth_searching",
        """
            M9 22 V14.4 L4.4 19 L3 17.6 L8.6 12 L3 6.4 L4.4 5 L9 9.6 V2 h1 l5.7 5.7 L11.4 12 l4.3 4.3
            L10 22 H9 Z
            M11 9.6 L12.9 7.7 L11 5.85 V9.6 Z
            m0 8.55 L12.9 16.3 L11 14.4 v3.75 Z
            m5.55 -3.8 L14.25 12 l2.3 -2.3 q0.23 0.55 0.36 1.13 T17.05 12 t-0.14 1.19
            q-0.14 0.59 -0.36 1.16 Z
            M19.5 17.2 L18.25 16 q0.5 -0.93 0.78 -1.94 T19.3 12 T19.03 9.94 Q18.75 8.92 18.25 8
            L19.5 6.75 q0.73 1.2 1.11 2.52 T21 12 t-0.39 2.71 Q20.23 16.02 19.5 17.2 Z
        """
    )

    val call by icon(
        "call",
        """
            M19.95 21 q-3.13 0 -6.18 -1.36 T8.23 15.78 Q5.73 13.27 4.36 10.23 T3 4.05 Q3 3.6 3.3 3.3
            T4.05 3 H8.1 Q8.45 3 8.73 3.24 T9.05 3.8 L9.7 7.3 Q9.75 7.7 9.68 7.97 T9.4 8.45
            L6.98 10.9 q0.5 0.93 1.19 1.79 t1.51 1.66 q0.78 0.78 1.63 1.44 T13.1 17 l2.35 -2.35
            q0.22 -0.23 0.59 -0.34 t0.71 -0.06 l3.45 0.7 q0.35 0.1 0.57 0.36 T21 15.9 v4.05
            q0 0.45 -0.3 0.75 T19.95 21 Z
            M6.03 9 L7.68 7.35 L7.25 5 H5.03 Q5.15 6.02 5.38 7.02 T6.03 9 Z
            m8.95 8.95 q0.97 0.43 1.99 0.68 T19 18.95 v-2.2 L16.65 16.27 l-1.68 1.68 Z
            M6.03 9 Z
            m8.95 8.95 Z
        """
    )

    val stack by icon(
        "stack",
        """
            M6 14 v2 H4 Q3.18 16 2.59 15.41 T2 14 V4 Q2 3.17 2.59 2.59 T4 2 H14 q0.83 0 1.41 0.59
            T16 4 V6 H14 V4 H4 V14 H6 Z
            m4 8 Q9.18 22 8.59 21.41 T8 20 V10 Q8 9.17 8.59 8.59 T10 8 H20 q0.83 0 1.41 0.59 T22 10
            V20 q0 0.82 -0.59 1.41 T20 22 H10 Z
            m0 -2 H20 V10 H10 V20 Z
            m5 -5 Z
        """
    )
}
