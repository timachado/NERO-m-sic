plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
if (file("google-services.json").isFile) { apply(plugin = "com.google.gms.google-services") }
android {
    namespace = "br.com.timachado.neromusic"
    compileSdk = 36
    defaultConfig {
        applicationId = "br.com.timachado.neromusic"
        minSdk = 26
        targetSdk = 35
        versionCode = 288
        versionName = "2.0.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    kotlinOptions { jvmTarget = "17" }
}
// Both variants use the same catalogue and dependency conflict resolution.
configurations.configureEach {
    exclude(group = "com.google.firebase", module = "protolite-well-known-types")
}
dependencies {
    implementation("com.google.android.gms:play-services-cast-framework:21.5.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.github.teamnewpipe:newpipeextractor:0.27.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-firestore")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Keep the player, UI and session on the same stable release.
    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
