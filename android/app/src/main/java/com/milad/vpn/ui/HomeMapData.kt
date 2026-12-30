package com.milad.vpn.ui

/**
 * Detailed world coastline data for the home globe (4.3.9 home polish).
 *
 * Each polygon is an ordered list of (longitude, latitude) points, drawn by
 * [HomeWorldMap] with an equirectangular projection. Compared with the legacy
 * [HomeMapLand] (6 coarse blobs), this data has 19 polygons and roughly 380
 * points: recognisable continent shapes, plus the larger islands (Greenland,
 * the United Kingdom, Iceland, Japan, Australia, New Zealand, Madagascar,
 * Borneo, Sumatra, Java, New Guinea, Sri Lanka, Taiwan, Luzon and Cuba).
 *
 * The coordinates are simplified, hand-drawn coastlines, accurate enough for
 * a small globe rendering; they are not survey data. Longitude is -180..180
 * and latitude is -90..90.
 */
internal val HomeMapLandDetailed: List<List<Pair<Float, Float>>> = listOf(
    // North America (mainland, including Central America).
    listOf(
        -168f to 66f, -165f to 60f, -158f to 58f, -153f to 58f, -148f to 61f,
        -143f to 60f, -137f to 58f, -132f to 55f, -128f to 51f, -125f to 49f,
        -124f to 43f, -121f to 37f, -117f to 33f, -112f to 29f, -109f to 25f,
        -106f to 22f, -102f to 19f, -97f to 16f, -93f to 15f, -89f to 14f,
        -86f to 12f, -83f to 9f, -80f to 8f, -77f to 8f, -80f to 9f,
        -83f to 10f, -86f to 12f, -88f to 14f, -90f to 14f, -92f to 15f,
        -94f to 17f, -96f to 19f, -97f to 22f, -97f to 26f, -94f to 29f,
        -90f to 29f, -85f to 30f, -82f to 28f, -81f to 25f, -80f to 27f,
        -81f to 30f, -80f to 32f, -77f to 35f, -75f to 38f, -74f to 40f,
        -71f to 41f, -69f to 44f, -66f to 45f, -61f to 46f, -56f to 47f,
        -53f to 48f, -55f to 51f, -59f to 54f, -63f to 56f, -66f to 58f,
        -70f to 60f, -75f to 62f, -80f to 63f, -85f to 66f, -90f to 66f,
        -94f to 68f, -100f to 69f, -110f to 68f, -120f to 69f, -130f to 70f,
        -140f to 70f, -150f to 71f, -158f to 71f, -165f to 68f, -168f to 66f,
    ),
    // Greenland.
    listOf(
        -55f to 60f, -50f to 60f, -44f to 60f, -40f to 63f, -35f to 66f,
        -30f to 68f, -25f to 70f, -22f to 70f, -20f to 73f, -25f to 76f,
        -32f to 76f, -40f to 75f, -48f to 74f, -54f to 72f, -57f to 70f,
        -58f to 66f, -55f to 62f, -55f to 60f,
    ),
    // South America.
    listOf(
        -79f to 9f, -76f to 11f, -72f to 12f, -68f to 11f, -64f to 10f,
        -61f to 9f, -58f to 7f, -54f to 6f, -52f to 4f, -51f to 1f,
        -49f to -1f, -45f to -2f, -41f to -3f, -38f to -5f, -35f to -8f,
        -36f to -11f, -38f to -14f, -39f to -18f, -40f to -21f, -42f to -23f,
        -46f to -24f, -48f to -27f, -50f to -30f, -53f to -33f, -56f to -36f,
        -59f to -39f, -62f to -41f, -65f to -43f, -66f to -46f, -68f to -49f,
        -69f to -52f, -70f to -54f, -72f to -54f, -74f to -51f, -74f to -47f,
        -73f to -43f, -73f to -39f, -72f to -35f, -71f to -31f, -70f to -27f,
        -70f to -23f, -70f to -19f, -72f to -16f, -75f to -15f, -77f to -12f,
        -79f to -9f, -81f to -6f, -81f to -3f, -80f to 0f, -80f to 3f,
        -79f to 6f, -79f to 9f,
    ),
    // Africa.
    listOf(
        -17f to 15f, -16f to 19f, -15f to 24f, -13f to 28f, -10f to 31f,
        -6f to 34f, -2f to 35f, 2f to 37f, 7f to 37f, 11f to 34f,
        15f to 32f, 20f to 32f, 25f to 32f, 29f to 31f, 32f to 31f,
        34f to 28f, 36f to 24f, 38f to 21f, 39f to 18f, 41f to 15f,
        43f to 12f, 46f to 11f, 50f to 12f, 51f to 11f, 50f to 8f,
        47f to 4f, 44f to 1f, 41f to -2f, 40f to -5f, 40f to -9f,
        39f to -13f, 38f to -17f, 35f to -20f, 33f to -24f, 30f to -29f,
        28f to -33f, 24f to -34f, 20f to -35f, 17f to -32f, 16f to -28f,
        14f to -23f, 13f to -19f, 12f to -16f, 13f to -12f, 12f to -8f,
        10f to -4f, 9f to 1f, 6f to 4f, 3f to 5f, 0f to 5f,
        -4f to 5f, -8f to 5f, -12f to 7f, -15f to 10f, -17f to 13f,
        -17f to 15f,
    ),
    // Eurasia (Europe and Asia as one landmass).
    listOf(
        -10f to 36f, -9f to 39f, -9f to 43f, -4f to 44f, -2f to 44f,
        -1f to 46f, 0f to 48f, 2f to 51f, 4f to 52f, 7f to 54f,
        8f to 57f, 10f to 59f, 7f to 60f, 5f to 61f, 7f to 63f,
        11f to 65f, 15f to 67f, 19f to 69f, 24f to 71f, 29f to 71f,
        33f to 70f, 38f to 68f, 43f to 68f, 48f to 69f, 53f to 69f,
        58f to 69f, 63f to 69f, 68f to 71f, 73f to 72f, 78f to 73f,
        83f to 74f, 88f to 75f, 93f to 76f, 98f to 77f, 103f to 77f,
        108f to 75f, 113f to 73f, 118f to 73f, 123f to 72f, 128f to 72f,
        133f to 72f, 138f to 72f, 143f to 72f, 148f to 71f, 153f to 70f,
        158f to 69f, 163f to 68f, 168f to 66f, 173f to 65f, 178f to 65f,
        178f to 63f, 173f to 61f, 168f to 60f, 163f to 59f, 160f to 56f,
        158f to 53f, 156f to 51f, 152f to 55f, 149f to 59f, 145f to 59f,
        142f to 55f, 141f to 50f, 140f to 45f, 139f to 40f, 136f to 36f,
        133f to 34f, 130f to 33f, 127f to 35f, 124f to 38f, 122f to 38f,
        120f to 34f, 119f to 30f, 117f to 25f, 114f to 22f, 110f to 20f,
        108f to 18f, 106f to 13f, 104f to 9f, 102f to 7f, 100f to 6f,
        98f to 9f, 96f to 13f, 94f to 16f, 92f to 20f, 90f to 22f,
        88f to 22f, 86f to 20f, 83f to 18f, 80f to 15f, 78f to 10f,
        76f to 8f, 74f to 11f, 73f to 16f, 72f to 20f, 70f to 21f,
        67f to 24f, 64f to 25f, 61f to 25f, 58f to 25f, 56f to 27f,
        54f to 27f, 52f to 28f, 50f to 29f, 48f to 30f, 46f to 29f,
        43f to 28f, 40f to 28f, 38f to 26f, 36f to 26f, 35f to 28f,
        34f to 30f, 36f to 36f, 33f to 36f, 30f to 36f, 27f to 37f,
        24f to 36f, 22f to 37f, 20f to 40f, 19f to 42f, 16f to 43f,
        13f to 44f, 10f to 44f, 7f to 44f, 4f to 43f, 2f to 42f,
        0f to 40f, -2f to 37f, -5f to 36f, -8f to 37f, -10f to 36f,
    ),
    // United Kingdom.
    listOf(
        -5f to 50f, -3f to 53f, -5f to 55f, -4f to 57f, -2f to 58f,
        0f to 54f, 1f to 52f, 0f to 51f, -2f to 51f, -4f to 50f, -5f to 50f,
    ),
    // Iceland.
    listOf(
        -22f to 64f, -19f to 63f, -15f to 64f, -14f to 65f, -17f to 66f,
        -21f to 66f, -24f to 65f, -22f to 64f,
    ),
    // Japan.
    listOf(
        130f to 31f, 132f to 33f, 134f to 34f, 136f to 35f, 138f to 35f,
        140f to 36f, 141f to 39f, 141f to 42f, 143f to 44f, 145f to 44f,
        143f to 42f, 141f to 41f, 140f to 38f, 138f to 37f, 135f to 35f,
        132f to 33f, 130f to 31f,
    ),
    // Australia.
    listOf(
        113f to -22f, 114f to -28f, 115f to -32f, 116f to -35f, 119f to -35f,
        122f to -34f, 125f to -33f, 129f to -32f, 132f to -32f, 135f to -35f,
        137f to -35f, 140f to -38f, 143f to -39f, 146f to -39f, 149f to -37f,
        150f to -35f, 153f to -32f, 153f to -27f, 152f to -24f, 150f to -22f,
        147f to -19f, 144f to -15f, 142f to -11f, 141f to -13f, 139f to -17f,
        136f to -15f, 135f to -12f, 132f to -11f, 130f to -13f, 127f to -14f,
        124f to -15f, 121f to -17f, 118f to -20f, 115f to -21f, 113f to -22f,
    ),
    // New Zealand.
    listOf(
        167f to -45f, 169f to -43f, 171f to -42f, 173f to -41f, 175f to -39f,
        177f to -38f, 176f to -40f, 174f to -41f, 172f to -43f, 169f to -45f,
        167f to -46f, 167f to -45f,
    ),
    // Madagascar.
    listOf(
        44f to -16f, 47f to -15f, 50f to -16f, 49f to -19f, 48f to -22f,
        46f to -24f, 44f to -25f, 43f to -22f, 43f to -19f, 44f to -16f,
    ),
    // Borneo.
    listOf(
        109f to 1f, 110f to 2f, 112f to 4f, 114f to 5f, 116f to 6f,
        118f to 4f, 118f to 1f, 117f to -2f, 115f to -3f, 112f to -3f,
        110f to -2f, 109f to 1f,
    ),
    // Sumatra.
    listOf(
        95f to 5f, 97f to 4f, 99f to 2f, 101f to 0f, 103f to -2f,
        105f to -4f, 106f to -6f, 104f to -6f, 102f to -4f, 100f to -1f,
        98f to 2f, 96f to 4f, 95f to 5f,
    ),
    // Java.
    listOf(
        105f to -6f, 107f to -7f, 110f to -7f, 112f to -7f, 114f to -8f,
        114f to -9f, 112f to -8f, 109f to -8f, 106f to -7f, 105f to -6f,
    ),
    // New Guinea.
    listOf(
        131f to -1f, 133f to -2f, 136f to -3f, 138f to -3f, 141f to -3f,
        143f to -4f, 145f to -5f, 147f to -6f, 149f to -8f, 150f to -10f,
        147f to -9f, 145f to -8f, 142f to -8f, 140f to -8f, 138f to -7f,
        136f to -5f, 134f to -3f, 131f to -1f,
    ),
    // Sri Lanka.
    listOf(
        80f to 9f, 81f to 8f, 81f to 6f, 80f to 6f, 79f to 8f, 80f to 9f,
    ),
    // Taiwan.
    listOf(
        120f to 22f, 121f to 23f, 121f to 25f, 120f to 24f, 120f to 22f,
    ),
    // Luzon (Philippines).
    listOf(
        120f to 18f, 122f to 18f, 122f to 16f, 121f to 14f, 120f to 14f,
        120f to 16f, 120f to 18f,
    ),
    // Cuba.
    listOf(
        -85f to 22f, -82f to 23f, -79f to 22f, -76f to 21f, -74f to 20f,
        -76f to 21f, -79f to 22f, -82f to 22f, -85f to 22f,
    ),
)
