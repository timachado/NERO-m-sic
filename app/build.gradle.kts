plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
if (file("google-services.json").isFile) { apply(plugin = "com.google.gms.google-services") }
android {
    namespace = "br.com.timachado.neromusic"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "br.com.timachado.neromusic"
        minSdk = 26
        targetSdk = 35
        versionCode = 312
        versionName = "2.0.30"
        // Demo CI remains isolated. Live QA and commercial activation require explicit configuration.
        buildConfigField("boolean","NERO_AUDIO_SPOT_PILOT",(System.getenv("NERO_AUDIO_SPOT_PILOT")=="true").toString())
        val adTest = System.getenv("NERO_ADMOB_TEST") == "true"
        val adLive = System.getenv("NERO_ADMOB_LIVE") == "true"
        val adQa = System.getenv("NERO_ADMOB_LIVE_QA") == "true"
        val adReleaseApproved = System.getenv("NERO_ADMOB_COMMERCIAL_APPROVED") == "true"
        val adQaDeviceIds = System.getenv("NERO_ADMOB_TEST_DEVICE_IDS").orEmpty().split(',').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
        require(!(adTest && adLive)) { "Choose either demo or live ads" }
        require(!adQa || (adLive && !adReleaseApproved)) { "Live QA must not enable commercial release" }
        require(!adReleaseApproved || (adLive && !adQa)) { "Commercial approval must be explicit and separate from QA" }
        require(!adLive || adQa || adReleaseApproved) { "Real ad units require live QA or explicit commercial approval" }
        require(adQaDeviceIds.all { Regex("[A-F0-9]{32}").matches(it) }) { "Invalid AdMob SDK test device hash" }
        require(!adQa || adQaDeviceIds.isNotEmpty()) { "Live QA requires configured test device hashes" }
        require(adQa || adQaDeviceIds.isEmpty()) { "Test device allowlist must not be embedded in a non-QA build" }
        buildConfigField("boolean","NERO_ADMOB_LIVE_QA",adQa.toString())
        buildConfigField("String","NERO_ADMOB_QA_DEVICES","\""+adQaDeviceIds.joinToString(",")+"\"")
        manifestPlaceholders["neroAdMobAppId"] = "ca-app-pub-8629466747275998~2302360430"
        buildConfigField("boolean","NERO_ADMOB_ENABLED",(adTest || adLive).toString())
        buildConfigField("boolean","NERO_ADMOB_TEST",adTest.toString())
        val bannerId = if(adLive) "ca-app-pub-8629466747275998/6372633239" else "ca-app-pub-3940256099942544/6300978111"
        val interstitialId = if(adLive) "ca-app-pub-8629466747275998/3098556452" else "ca-app-pub-3940256099942544/1033173712"
        // Publisher native unit confirmed in the AdMob console; demo builds still use Google sample IDs.
        val liveNativeId = System.getenv("NERO_ADMOB_NATIVE_UNIT")?.trim()?.takeIf { it.isNotBlank() } ?: "ca-app-pub-8629466747275998/3448669572"
        require(liveNativeId.isEmpty() || Regex("ca-app-pub-8629466747275998/[0-9]{10}").matches(liveNativeId)) { "Invalid publisher native ad unit" }
        require(!adLive || liveNativeId.isNotBlank()) { "Configure the publisher native ad unit before live QA or commercialization" }
        val nativeId = if(adTest) "ca-app-pub-3940256099942544/2247696110" else if(adLive) liveNativeId else ""
        buildConfigField("String","NERO_ADMOB_NATIVE","\""+nativeId+"\"")
        buildConfigField("String","NERO_ADMOB_BANNER","\""+bannerId+"\"")
        buildConfigField("String","NERO_ADMOB_INTERSTITIAL","\""+interstitialId+"\"")
        buildConfigField("boolean", "FULL_FEATURES", "true")
        // TV casting remains on experiment/nero-tv-build-197, not in commercial builds.
        buildConfigField("boolean", "NERO_TV_EXPERIMENT", "false")
        buildConfigField("boolean", "NERO_FCM_DIAGNOSTIC", "false")
        // Fail closed until the backend and its quota/privacy controls are approved.
        buildConfigField("boolean", "NERO_IDENTIFY_ENABLED", (System.getenv("NERO_IDENTIFY_ENABLED")=="true").toString())
        buildConfigField("boolean", "NERO_LYRICS_AI_ENABLED", "false")
        buildConfigField("boolean", "NERO_ONLINE_LYRICS_PILOT", (System.getenv("NERO_ONLINE_LYRICS_PILOT")=="true").toString())
        val supabaseUrl = System.getenv("NERO_SUPABASE_URL").orEmpty().trim().trimEnd('/')
        val supabaseKey = System.getenv("NERO_SUPABASE_PUBLISHABLE_KEY").orEmpty().trim()
        val googleClient = System.getenv("NERO_GOOGLE_CLIENT_ID").orEmpty().trim()
        require(supabaseUrl.isEmpty() || Regex("https://[a-z0-9]+\\.supabase\\.co").matches(supabaseUrl)) { "Invalid Supabase URL" }
        require(supabaseKey.isEmpty() || Regex("sb_publishable_[A-Za-z0-9_-]+").matches(supabaseKey)) { "Use a Supabase publishable key, never a secret/service role key" }
        require(googleClient.isEmpty() || Regex("[A-Za-z0-9_-]+\\.apps\\.googleusercontent\\.com").matches(googleClient)) { "Invalid Google OAuth client ID" }
        buildConfigField("String","SUPABASE_URL","\""+supabaseUrl+"\"")
        buildConfigField("String","SUPABASE_KEY","\""+supabaseKey+"\"")
        buildConfigField("String","GOOGLE_CLIENT","\""+googleClient+"\"")
        // Canonical NERO share host approved for the T.I. Machado WordPress App Links plugin.
        val shareHost = "timachado.ifree.page"
        require(shareHost.isEmpty() || Regex("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+").matches(shareHost)) { "Invalid share host" }
        manifestPlaceholders["neroShareHost"] = shareHost.ifEmpty { "nero-share-unconfigured.invalid" }
        buildConfigField("String","SHARE_HOST","\""+shareHost+"\"")
        val catalogEndpoint = System.getenv("NERO_YOUTUBE_ENDPOINT").orEmpty()
        require(catalogEndpoint.isEmpty() || Regex("https://[A-Za-z0-9.-]+(?::443)?/[A-Za-z0-9/_-]+").matches(catalogEndpoint)) { "Invalid YouTube endpoint" }
        buildConfigField("String","YOUTUBE_ENDPOINT","\""+catalogEndpoint+"\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
// Both variants use the same catalogue and dependency conflict resolution.
configurations.configureEach {
    exclude(group = "com.google.firebase", module = "protolite-well-known-types")
}
dependencies {
    implementation("com.google.android.gms:play-services-ads:25.6.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    implementation("com.google.android.gms:play-services-cast-framework:22.3.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("com.github.teamnewpipe:newpipeextractor:0.27.2")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")
    testImplementation("junit:junit:4.13.2")
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.6.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.6.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Keep the player, UI and session on the same stable release.
    val media3Version = "1.12.0-rc02"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
}
