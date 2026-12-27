package com.rnote.android.ui.settingspage

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.PointerIcon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.PathParser

// The 18 cursor shapes of the web app, the same files as the svg files of web/src/ui/cursors, so
// that the cursor picker shows the real shape of each cursor on the button and in the grid, as
// the web does. Generated from those files; the parser reads the small subset of SVG they use:
// <svg viewBox>, <g transform>, <path d style> and <circle cx cy r style>, filled, never stroked.
internal object CursorShapes {
    private val svgs: Map<String, String> = mapOf(
        "beam-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><circle style="font-variation-settings:'wght' 800;fill:url(#radialGradient964-3);fill-opacity:1;stroke-width:6.43196;stroke-linejoin:bevel" cx="32" cy="32" r="8.4507761" /><circle style="font-variation-settings:'wght' 800;fill:#ff6363;fill-opacity:1;stroke-width:3.21159;stroke-linejoin:bevel" cx="32" cy="32" r="4.2196307" /></svg>""",
        "beam-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><circle style="font-variation-settings:'wght' 800;fill:url(#radialGradient964-3);fill-opacity:1;stroke-width:4.34213;stroke-linejoin:bevel" cx="32" cy="32" r="5.7050133" /><circle style="font-variation-settings:'wght' 800;fill:#ff6363;fill-opacity:1;stroke-width:2.29117;stroke-linejoin:bevel" cx="32" cy="32" r="3.0103028" /></svg>""",
        "beam-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><circle style="font-variation-settings:'wght' 800;fill:url(#radialGradient964-3);fill-opacity:1;stroke-width:2.58771;stroke-linejoin:bevel" cx="32" cy="32" r="3.3999286" /><circle style="font-variation-settings:'wght' 800;fill:#ff6363;fill-opacity:1;stroke-width:1.031;stroke-linejoin:bevel" cx="32" cy="32" r="1.3546007" /></svg>""",
        "crosshair-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><g transform="matrix(1.300035,0,0,0.79231283,-9.6011218,6.6459878)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:1.045;stroke-linejoin:bevel" d="M 33.55019,31.121519 38.391181,30.394246 V 33.605751 L 33.55019,32.87848 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.92699;stroke-linejoin:bevel" d="M 33.823542,31.4403 38.11783,30.795159 V 33.204838 L 33.823542,32.559699 Z" /></g><g transform="matrix(-1.300035,0,0,-0.79231283,73.601124,57.354008)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:1.045;stroke-linejoin:bevel" d="M 33.55019,31.121519 38.391181,30.394246 V 33.605751 L 33.55019,32.87848 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.92699;stroke-linejoin:bevel" d="M 33.823542,31.4403 38.11783,30.795159 V 33.204838 L 33.823542,32.559699 Z" /></g><g transform="matrix(0,1.300035,-0.79231283,0,57.354011,-9.6011259)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:1.045;stroke-linejoin:bevel" d="M 33.55019,31.121519 38.391181,30.394246 V 33.605751 L 33.55019,32.87848 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.92699;stroke-linejoin:bevel" d="M 33.823542,31.4403 38.11783,30.795159 V 33.204838 L 33.823542,32.559699 Z" /></g><g transform="matrix(0,-1.300035,0.79231283,0,6.6459908,73.601122)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:1.045;stroke-linejoin:bevel" d="M 33.55019,31.121519 38.391181,30.394246 V 33.605751 L 33.55019,32.87848 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.92699;stroke-linejoin:bevel" d="M 33.823542,31.4403 38.11783,30.795159 V 33.204838 L 33.823542,32.559699 Z" /></g></svg>""",
        "crosshair-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.903739;stroke-linejoin:bevel" d="M 33.340631,31.240277 37.527201,30.611318 V 33.388683 L 33.340631,32.759725 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.80168;stroke-linejoin:bevel" d="M 33.57703,31.515964 37.290803,30.958036 V 33.041967 L 33.57703,32.48404 Z" /><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.903739;stroke-linejoin:bevel" d="M 31.240275,30.659373 30.611316,26.472802 H 33.388681 L 32.759723,30.659373 Z" /><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.903739;stroke-linejoin:bevel" d="M 30.659369,32.759727 26.472799,33.388686 V 30.611321 L 30.659369,31.240277 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.80168;stroke-linejoin:bevel" d="M 31.515962,30.422972 30.958034,26.7092 H 33.041965 L 32.484038,30.422972 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.80168;stroke-linejoin:bevel" d="M 30.42297,32.48404 26.709197,33.041968 V 30.958037 L 30.42297,31.515964 Z" /><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.903739;stroke-linejoin:bevel" d="M 32.759723,33.340631 33.388682,37.527202 H 30.611318 L 31.240275,33.340631 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;stroke-width:0.80168;stroke-linejoin:bevel" d="M 32.484038,33.577032 33.041966,37.290804 H 30.958035 L 31.515962,33.577032 Z" /></svg>""",
        "crosshair-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke:none;stroke-width:0.940334;stroke-linejoin:bevel;stroke-opacity:1" d="M 28.903885,31.350253 32.000001,31.411791 35.096115,31.350252 V 32.649746 L 32.000001,32.588208 28.903885,32.649748 Z" /><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke:none;stroke-width:0.940334;stroke-linejoin:bevel;stroke-opacity:1" d="M 31.350253,35.096115 31.411791,31.999999 31.350252,28.903885 H 32.649746 L 32.588208,31.999999 32.649748,35.096115 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;fill-opacity:1;stroke:none;stroke-width:0.763361;stroke-linejoin:bevel;stroke-opacity:1" d="M 29.10881,31.541457 32.013129,31.662486 34.89119,31.541454 V 32.458544 L 32.013129,32.337515 29.10881,32.458545 Z" /><path style="font-variation-settings:'wght' 800;fill:#262626;fill-opacity:1;stroke:none;stroke-width:0.763361;stroke-linejoin:bevel;stroke-opacity:1" d="M 31.541457,34.89119 31.662486,31.986871 31.541454,29.10881 H 32.458544 L 32.337515,31.986871 32.458545,34.89119 Z" /></svg>""",
        "dot-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><path style="color:#000000;fill:#f1f1f1;stroke-width:2.90347" d="m 32,27.395296 c -2.532052,0 -4.604704,2.072652 -4.604704,4.604704 0,2.532052 2.072652,4.604704 4.604704,4.604704 2.532052,0 4.604704,-2.072652 4.604704,-4.604704 0,-2.532052 -2.072652,-4.604704 -4.604704,-4.604704 z m 0,1.984786 c 1.459561,0 2.619918,1.160356 2.619918,2.619918 0,1.459562 -1.160357,2.619918 -2.619918,2.619918 -1.45956,0 -2.619918,-1.160356 -2.619918,-2.619918 0,-1.459562 1.160358,-2.619918 2.619918,-2.619918 z" /><path style="color:#000000;fill:#3f3f3f;fill-opacity:1;stroke-width:2.3676" d="m 32,28.245144 c -2.064735,0 -3.754856,1.690121 -3.754856,3.754856 0,2.064734 1.690121,3.754856 3.754856,3.754856 2.064734,0 3.754856,-1.690122 3.754856,-3.754856 0,-2.064735 -1.690122,-3.754856 -3.754856,-3.754856 z m 0,1.618472 c 1.190183,0 2.136383,0.9462 2.136383,2.136384 0,1.190183 -0.9462,2.136383 -2.136383,2.136383 -1.190183,0 -2.136384,-0.946199 -2.136384,-2.136383 0,-1.190184 0.946201,-2.136384 2.136384,-2.136384 z" /></svg>""",
        "dot-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><path style="color:#000000;fill:#f1f1f1;stroke-width:2.14468" d="m 32,28.598685 c -1.870327,0 -3.401315,1.530988 -3.401315,3.401315 0,1.870327 1.530988,3.401314 3.401315,3.401314 1.870327,0 3.401314,-1.530987 3.401314,-3.401314 0,-1.870327 -1.530987,-3.401315 -3.401314,-3.401315 z m 0,1.466084 c 1.07812,0 1.935231,0.85711 1.935231,1.935231 0,1.078121 -0.857111,1.935231 -1.935231,1.935231 -1.07812,0 -1.935231,-0.85711 -1.935231,-1.935231 1e-6,-1.078121 0.857111,-1.935231 1.935231,-1.935231 z" /><path style="color:#000000;fill:#3f3f3f;fill-opacity:1;stroke-width:1.53594" d="m 32.000001,29.564104 c -1.33946,0 -2.435897,1.096437 -2.435897,2.435897 0,1.339459 1.096437,2.435895 2.435897,2.435895 1.339459,0 2.435895,-1.096436 2.435895,-2.435895 0,-1.33946 -1.096436,-2.435897 -2.435895,-2.435897 z m 0,1.049955 c 0.77211,0 1.38594,0.613831 1.38594,1.385942 0,0.77211 -0.61383,1.38594 -1.38594,1.38594 -0.77211,0 -1.385942,-0.61383 -1.385942,-1.38594 10e-7,-0.772111 0.613832,-1.385942 1.385942,-1.385942 z" /></svg>""",
        "dot-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32"><path style="color:#000000;fill:#f1f1f1;stroke-width:1.07198" d="m 32,30.299915 c -0.934849,0 -1.700085,0.765236 -1.700085,1.700085 0,0.934849 0.765236,1.700085 1.700085,1.700085 0.934849,0 1.700085,-0.765236 1.700085,-1.700085 0,-0.934849 -0.765236,-1.700085 -1.700085,-1.700085 z m 0,0.732795 c 0.538878,0 0.967289,0.428411 0.96729,0.96729 -10e-7,0.538879 -0.428412,0.96729 -0.96729,0.96729 -0.538879,0 -0.96729,-0.428411 -0.96729,-0.96729 0,-0.538879 0.428411,-0.96729 0.96729,-0.96729 z" /><path style="fill:#3f3f3f;stroke-width:0" d="M 32.96729,32 A 0.9672897,0.9672897 0 0 1 32,32.96729 0.9672897,0.9672897 0 0 1 31.03271,32 0.9672897,0.9672897 0 0 1 32,31.03271 0.9672897,0.9672897 0 0 1 32.96729,32 Z" /></svg>""",
        "invisible" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="16 16 32 32" />""",
        "teardrop-n-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="translate(-3.5965395,-1.1300847)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.293634" d="m 12.063206,9.1445036 c 0,0 -1.247986,1.1832534 -1.247986,2.2778974 0,1.094642 0.567664,1.614888 1.247986,1.614888 0.680322,0 1.247986,-0.520246 1.247986,-1.614888 0,-1.094645 -1.247986,-2.2778974 -1.247986,-2.2778974 z m 0,0.5555216 c 0,0 0.91519,0.9196298 0.91519,1.7223758 0,0.802742 -0.416284,1.184423 -0.91519,1.184423 -0.498906,0 -0.91519,-0.381681 -0.91519,-1.184423 0,-0.802746 0.91519,-1.7223758 0.91519,-1.7223758 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.239252" d="m 12.063206,9.5487272 c 0,0 -1.016691,1.0219598 -1.016692,1.9138688 0,0.891907 0.462371,1.31575 1.016692,1.31575 0.554322,0 1.016692,-0.423843 1.016692,-1.31575 0,-0.89191 -1.016692,-1.9138688 -1.016692,-1.9138688 z m 0,0.5451198 c 0,0 0.731154,0.734518 0.731154,1.375779 0,0.64126 -0.33261,0.946389 -0.731154,0.946389 -0.398544,0 -0.731153,-0.30513 -0.731153,-0.946389 0,-0.641261 0.731153,-1.375779 0.731153,-1.375779 z" /></g></svg>""",
        "teardrop-n-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="translate(-1e-7,-0.31747282)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
        "teardrop-n-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="matrix(0.66707981,0,0,0.66707981,2.8187242,2.6639042)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
        "teardrop-ne-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="matrix(-0.70710678,-0.70710678,-0.70710678,0.70710678,23.175929,10.244671)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.293634" d="m 12.063206,9.1445036 c 0,0 -1.247986,1.1832534 -1.247986,2.2778974 0,1.094642 0.567664,1.614888 1.247986,1.614888 0.680322,0 1.247986,-0.520246 1.247986,-1.614888 0,-1.094645 -1.247986,-2.2778974 -1.247986,-2.2778974 z m 0,0.5555216 c 0,0 0.91519,0.9196298 0.91519,1.7223758 0,0.802742 -0.416284,1.184423 -0.91519,1.184423 -0.498906,0 -0.91519,-0.381681 -0.91519,-1.184423 0,-0.802746 0.91519,-1.7223758 0.91519,-1.7223758 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.239252" d="m 12.063206,9.5487272 c 0,0 -1.016691,1.0219598 -1.016692,1.9138688 0,0.891907 0.462371,1.31575 1.016692,1.31575 0.554322,0 1.016692,-0.423843 1.016692,-1.31575 0,-0.89191 -1.016692,-1.9138688 -1.016692,-1.9138688 z m 0,0.5451198 c 0,0 0.731154,0.734518 0.731154,1.375779 0,0.64126 -0.33261,0.946389 -0.731154,0.946389 -0.398544,0 -0.731153,-0.30513 -0.731153,-0.946389 0,-0.641261 0.731153,-1.375779 0.731153,-1.375779 z" /></g></svg>""",
        "teardrop-ne-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="matrix(-0.70710678,-0.70710678,-0.70710678,0.70710678,20.344521,8.1084033)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
        "teardrop-ne-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="matrix(-0.47169666,-0.47169666,-0.47169666,0.47169666,16.541599,8.3791315)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
        "teardrop-nw-large" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="rotate(-45,8.9587734,13.349104)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.293634" d="m 12.063206,9.1445036 c 0,0 -1.247986,1.1832534 -1.247986,2.2778974 0,1.094642 0.567664,1.614888 1.247986,1.614888 0.680322,0 1.247986,-0.520246 1.247986,-1.614888 0,-1.094645 -1.247986,-2.2778974 -1.247986,-2.2778974 z m 0,0.5555216 c 0,0 0.91519,0.9196298 0.91519,1.7223758 0,0.802742 -0.416284,1.184423 -0.91519,1.184423 -0.498906,0 -0.91519,-0.381681 -0.91519,-1.184423 0,-0.802746 0.91519,-1.7223758 0.91519,-1.7223758 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.239252" d="m 12.063206,9.5487272 c 0,0 -1.016691,1.0219598 -1.016692,1.9138688 0,0.891907 0.462371,1.31575 1.016692,1.31575 0.554322,0 1.016692,-0.423843 1.016692,-1.31575 0,-0.89191 -1.016692,-1.9138688 -1.016692,-1.9138688 z m 0,0.5451198 c 0,0 0.731154,0.734518 0.731154,1.375779 0,0.64126 -0.33261,0.946389 -0.731154,0.946389 -0.398544,0 -0.731153,-0.30513 -0.731153,-0.946389 0,-0.641261 0.731153,-1.375779 0.731153,-1.375779 z" /></g></svg>""",
        "teardrop-nw-medium" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="rotate(-45,7.8550728,8.7199973)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
        "teardrop-nw-small" to """<svg xmlns="http://www.w3.org/2000/svg" width="32" height="32" viewBox="4.23333 4.23333 8.46667 8.46667"><g transform="matrix(0.47169666,-0.47169666,0.47169666,0.47169666,0.39173443,8.3791315)"><path style="font-variation-settings:'wght' 800;fill:#ffffff;fill-opacity:1;stroke-width:0.207534" d="m 9.3486863,10.262905 c 0,0.773671 -0.4011822,1.141437 -0.8820193,1.141437 -0.480837,0 -0.8820201,-0.367766 -0.8820201,-1.141437 1e-7,-0.7736709 0.8820201,-1.6101583 0.8820201,-1.6101583 0,0 0.8820193,0.8364869 0.8820193,1.6101583 z" /><path style="font-variation-settings:'wght' 800;fill:#1d1d1d;fill-opacity:1;stroke-width:0.161584" d="m 9.1533981,10.266504 c 0,0.602371 -0.3123564,0.888711 -0.6867313,0.888711 -0.3743747,0 -0.6867317,-0.28634 -0.6867317,-0.888711 10e-8,-0.6023725 0.6867317,-1.2926716 0.6867317,-1.2926716 0,0 0.6867313,0.6902987 0.6867313,1.2926716 z" /></g></svg>""",
    )

    private val cache = HashMap<String, CursorShape>()

    fun allIds(): Set<String> = svgs.keys

    fun shape(id: String): CursorShape? {
        cache[id]?.let { return it }
        val svg = svgs[id] ?: return null
        return parse(svg)?.also { cache[id] = it }
    }

    private val tagRegex = Regex("""<(/?)(g|path|circle)\b([^>]*?)(/?)>""")
    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    private fun attributes(text: String): Map<String, String> =
        attrRegex.findAll(text).associate { it.groupValues[1] to it.groupValues[2] }

    private fun parse(svg: String): CursorShape? {
        val viewBox = svg.substringAfter("viewBox=\"", "").substringBefore("\"")
            .trim().split(Regex("""[\s,]+""")).mapNotNull { it.toFloatOrNull() }
        if (viewBox.size != 4) return null
        val parts = ArrayList<CursorPart>()
        val stack = ArrayDeque<Matrix>()
        stack.addLast(Matrix())
        for (m in tagRegex.findAll(svg)) {
            val closing = m.groupValues[1] == "/"
            val tag = m.groupValues[2]
            val attrs = attributes(m.groupValues[3])
            val selfClosing = m.groupValues[4] == "/"
            when (tag) {
                "g" -> {
                    if (closing) {
                        if (stack.size > 1) stack.removeLast()
                    } else {
                        val parent = stack.last()
                        val own = matrixOf(attrs["transform"])
                        val next = Matrix(parent)
                        next.preConcat(own)
                        if (!selfClosing) stack.addLast(next) else Unit
                    }
                }
                "path", "circle" -> {
                    val style = styleOf(attrs["style"])
                    val fill = paintOf(style["fill"] ?: "#000000") ?: continue
                    val opacity = (style["fill-opacity"]?.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)
                    val path: Path = try {
                        if (tag == "path") {
                            val d = attrs["d"] ?: continue
                            PathParser.createPathFromPathData(d)
                        } else {
                            val cx = attrs["cx"]?.toFloatOrNull() ?: continue
                            val cy = attrs["cy"]?.toFloatOrNull() ?: continue
                            val r = attrs["r"]?.toFloatOrNull() ?: continue
                            Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
                        }
                    } catch (e: Exception) { continue }
                    path.transform(stack.last())
                    parts.add(CursorPart(path, fill, opacity))
                }
            }
        }
        return CursorShape(viewBox[0], viewBox[1], viewBox[2], viewBox[3], parts)
    }

    private fun styleOf(style: String?): Map<String, String> =
        (style ?: "").split(";").mapNotNull { item ->
            val i = item.indexOf(':')
            if (i <= 0) null else item.substring(0, i).trim() to item.substring(i + 1).trim()
        }.toMap()

    /** A colour, or null when the paint is `none` or a paint server that is not in the file. */
    private fun paintOf(paint: String): Int? {
        val p = paint.trim()
        if (p.equals("none", true) || p.startsWith("url(")) return null
        return try { AndroidColor.parseColor(p) } catch (e: Exception) { null }
    }

    private fun matrixOf(transform: String?): Matrix {
        val m = Matrix()
        val t = transform?.trim() ?: return m
        val mm = Regex("""matrix\(([^)]*)\)""").find(t)
        if (mm != null) {
            val v = mm.groupValues[1].split(Regex("""[\s,]+""")).mapNotNull { it.toFloatOrNull() }
            if (v.size == 6) m.setValues(floatArrayOf(v[0], v[2], v[4], v[1], v[3], v[5], 0f, 0f, 1f))
            return m
        }
        val tr = Regex("""translate\(([^)]*)\)""").find(t)
        if (tr != null) {
            val v = tr.groupValues[1].split(Regex("""[\s,]+""")).mapNotNull { it.toFloatOrNull() }
            if (v.isNotEmpty()) m.setTranslate(v[0], v.getOrElse(1) { 0f })
            return m
        }
        val ro = Regex("""rotate\(([^)]*)\)""").find(t)
        if (ro != null) {
            val v = ro.groupValues[1].split(Regex("""[\s,]+""")).mapNotNull { it.toFloatOrNull() }
            if (v.isNotEmpty()) m.setRotate(v[0], v.getOrElse(1) { 0f }, v.getOrElse(2) { 0f })
            return m
        }
        return m
    }
}

/** One filled shape of a cursor, in the coordinates of its viewBox. */
internal class CursorPart(val path: Path, val color: Int, val alpha: Float)

/** The shapes of one cursor: the viewBox and the filled parts of it. */
internal class CursorShape(
    val minX: Float, val minY: Float, val width: Float, val height: Float,
    val parts: List<CursorPart>,
) {
    /** In a square of [size] pixels. */
    fun draw(canvas: android.graphics.Canvas, size: Float, paint: Paint) {
        val scale = size / maxOf(width, height)
        val save = canvas.save()
        canvas.scale(scale, scale)
        canvas.translate(-minX, -minY)
        for (part in parts) {
            paint.color = part.color
            paint.alpha = (part.alpha * 255f).toInt().coerceIn(0, 255)
            canvas.drawPath(part.path, paint)
        }
        canvas.restoreToCount(save)
    }
}

/** The cursor [id] for the system, 32 dp large with its point in the middle, as in the web app. */
internal fun cursorIcon(context: android.content.Context, id: String): PointerIcon {
    if (id == "invisible") return PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
    val shape = CursorShapes.shape(id) ?: return PointerIcon.getSystemIcon(context, PointerIcon.TYPE_CROSSHAIR)
    val size = (32 * context.resources.displayMetrics.density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    shape.draw(android.graphics.Canvas(bitmap), size.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG))
    return PointerIcon.create(bitmap, size / 2f, size / 2f)
}

/** Draws the shape of cursor [id] in a square of [size]. */
@Composable
internal fun CursorShapeImage(id: String, size: Dp, modifier: Modifier = Modifier) {
    val shape = CursorShapes.shape(id)
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier = modifier.then(Modifier.size(size))) {
        if (shape == null) return@Canvas
        drawIntoCanvas { shape.draw(it.nativeCanvas, size.toPx(), paint) }
    }
}

/** The parts of the cursor [id] as the picker draws them; for tests. */
internal fun cursorPartCount(id: String): Int = CursorShapes.shape(id)?.parts?.size ?: 0
internal fun cursorShapeIds(): Set<String> = CursorShapes.allIds()
