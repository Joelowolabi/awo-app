// Generated from the wordmark's geometry.
package app.awo.ui.intro

/**
 * The wordmark, Aperture version, in the mark's units round the middle of its o, so that the o's ring is the icon's
 * ring. Android's splash screen shows it (drawable/awo_splash_name.xml) and the opening animation takes it over.
 */
internal object Name {
    /** One unit of the name, against the width of the splash screen's icon view: the word reaches 35
     *  of the 36 units the view shows round its middle, of the drawable's 108. */
    const val UNIT_OF_ICON = 35f / 72f / 50.2255f
    /** The middle of the word, which sits in the middle of the icon view. */
    const val MID_X = -34.8841f; const val MID_Y = -6.0688f
    /** The letters before the o, as x, y pairs: the A, the hole in the A, the w, and the A's tone mark. */
    val a = floatArrayOf(-81.8752f, 11.6637f, -68.9121f, -20.6675f, -66.3134f, -20.6675f, -53.4115f, 11.6637f, -55.8573f, 11.6637f, -59.4038f, 2.7516f, -75.8675f, 2.7516f, -79.4293f, 11.6637f)
    val aHole = floatArrayOf(-74.9045f, 0.4280f, -60.3210f, 0.4280f, -67.6127f, -17.7325f)
    val w = floatArrayOf(-51.6994f, -11.4955f, -49.2535f, -11.4955f, -41.9618f, 8.2395f, -34.7924f, -11.4955f, -32.7439f, -11.4955f, -25.5745f, 8.2395f, -18.2828f, -11.4955f, -15.7911f, -11.4955f, -24.3516f, 11.6637f, -26.4917f, 11.6637f, -33.7682f, -8.5299f, -41.0293f, 11.6637f, -43.1694f, 11.6637f)
    val aTone = floatArrayOf(-71.9389f, -31.2459f, -65.7631f, -25.4369f, -66.9248f, -24.3057f, -73.1312f, -29.9924f)
    /** The o's tone mark, corner by corner in the order of the icon's accent (Mark.accent), which it turns into. */
    val oTone = floatArrayOf(-5.3503f, -20.4535f, -4.1580f, -21.7070f, 2.0178f, -15.8981f, 0.8561f, -14.7669f)
    /** The ring's inside; its outside is the icon's ring. */
    const val INSIDE = 9.6611f
    const val DOT_Y = 17.3503f; const val DOT_R = 1.6815f
    /** The six lines inside the o, x0, y0, x1, y1 each, and how thick they are. */
    val edges = floatArrayOf(4.6353f, 0.9853f, -3.0277f, 9.4959f, 1.4644f, 4.5069f, -9.7375f, 2.1259f, -3.1709f, 3.5217f, -6.7098f, -7.3700f, -4.6353f, -0.9853f, 3.0277f, -9.4959f, -1.4644f, -4.5069f, 9.7375f, -2.1259f, 3.1709f, -3.5217f, 6.7098f, 7.3700f)
    const val EDGE = 0.6420f
}
