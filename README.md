# Nivora

A small Kotlin ads library for Android, built on Google's **GMA Next-Gen SDK** (AdMob). One object, `AdsManager`, handles consent, SDK setup, a splash screen ad and five ad formats:

| Format | How it loads | How it shows |
|---|---|---|
| [Splash](#splash-screen) | At launch | On the splash screen, with a timeout |
| [Interstitial](#interstitial) | One action before it is needed | Every Nth user action |
| [Rewarded](#rewarded) | When your reward button is visible | When the user taps the button |
| [App Open](#app-open) | When the app goes to the background | When the user comes back (automatic) |
| [Banner](#banner) | When its screen is visible | As soon as it loads |
| [Native](#native) | When its slot is about to be visible | Three ready-made sizes or your own layout, with optional auto-refresh |

**Why use it**

- **High show rate.** Ads are requested only when they are about to be shown.
- **No duplicate full-screen requests.** At most one interstitial, one rewarded and one App Open ad is held or loading at a time.
- **Nothing wasted.** An ad that loaded but wasn't shown is kept and reused at the next placement.
- **Expiry handling.** Interstitial and rewarded ads expire after 1 hour, App Open after 4 hours.
- **Consent built in.** Google's UMP consent form runs before any ad request.
- **Remote switches.** Every setting is a plain variable you can fill from Firebase Remote Config.
- **Safe flow.** `onContinue` and `onResult` run even when there is no ad, so the user is never stuck.
- **Analytics hook.** One callback reports every request, load, show and failure.

## Contents

1. [Requirements](#requirements)
2. [Installation](#installation)
3. [Quick start](#quick-start)
4. [Configuration](#configuration)
5. [Ad formats](#ad-formats)
6. [Firebase Remote Config](#firebase-remote-config)
7. [Premium users](#premium-users)
8. [Consent and privacy](#consent-and-privacy)
9. [Analytics](#analytics)
10. [Meta mediation (optional)](#meta-mediation-optional)
11. [API reference](#api-reference)
12. [Behaviour to know about](#behaviour-to-know-about)
13. [Troubleshooting](#troubleshooting)
14. [Release checklist](#release-checklist)
15. [Publishing the library (maintainer)](#publishing-the-library-maintainer)

## Requirements

| | Minimum |
|---|---|
| minSdk | 24 |
| compileSdk | 35 (newer AndroidX versions may ask for more) |
| Kotlin | 2.1 (or AGP 9, which includes it) |
| GMA Next-Gen SDK | Documented against 1.7.0 |
| AdMob account | An app ID, plus one ad unit ID per format you use |

## Installation

### Step 1: Add JitPack

`settings.gradle.kts`

```kotlin
dependencyResolutionManagement {
   repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
   repositories {
      google()
      mavenCentral()
      maven { url = uri("https://jitpack.io") }
   }
}
```

### Step 2: Add the library

`app/build.gradle.kts`

```kotlin
dependencies {
   implementation("com.github.fenil-vavaiya:Nivora:1.0.1")
}
```

`1.0.0` is a Git tag of the library. This one line also brings in the Google ads SDK, the consent SDK and the Meta adapter, so don't add those yourself.

### Step 3: Remove the old ads SDK

Delete `play-services-ads` from the app if you have it. It can't be in the same app as the Next-Gen SDK. If you still get a `Duplicate class` error, another library brings it in. Block it:

`app/build.gradle.kts`

```kotlin
configurations.configureEach {
    exclude(group = "com.google.android.gms", module = "play-services-ads")
    exclude(group = "com.google.android.gms", module = "play-services-ads-lite")
}
```

### Step 4: Add your AdMob app ID to the manifest

`app/src/main/AndroidManifest.xml`

```xml
<application>
    <!-- Google's TEST app ID. Replace it before release. -->
    <meta-data
        android:name="com.google.android.gms.ads.APPLICATION_ID"
        android:value="ca-app-pub-3940256099942544~3347511713" />
</application>
```

> **The app ID goes in two places.** The consent SDK reads it from the manifest, and the ads SDK reads it from `AdsManager.appId`. Both must be the same.

### Step 5: Add one settings file per app

The library holds the behaviour. Each app holds only its own IDs, in one file:

```kotlin
import com.roviora.nivora.AdsManager

object AdsSetup {
    fun apply() {
        if (BuildConfig.DEBUG) return // debug builds keep Google's test IDs

        AdsManager.appId = "ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy"
        AdsManager.interstitialId = "ca-app-pub-xxxxxxxxxxxxxxxx/1111111111"
        AdsManager.rewardedId = "ca-app-pub-xxxxxxxxxxxxxxxx/2222222222"
        AdsManager.appOpenId = "ca-app-pub-xxxxxxxxxxxxxxxx/3333333333"
        AdsManager.bannerId = "ca-app-pub-xxxxxxxxxxxxxxxx/4444444444"
        AdsManager.nativeId = "ca-app-pub-xxxxxxxxxxxxxxxx/5555555555"
    }
}
```

Call `AdsSetup.apply()` before `showSplashAd()` or `start()`. `BuildConfig` needs `buildFeatures { buildConfig = true }` in the app's `android` block.

## Quick start

```kotlin
import com.roviora.nivora.AdsManager

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // 1. Set your values first
        AdsManager.appId = "ca-app-pub-xxxxxxxxxxxxxxxx~yyyyyyyyyy"
        AdsManager.interstitialId = "ca-app-pub-xxxxxxxxxxxxxxxx/1111111111"
        AdsManager.isPremium = false // from your billing code

        // 2. Then start: consent form (if needed) + SDK setup
        //    With a splash screen, call showSplashAd() there instead. It does this for you.
        AdsManager.start(this)
    }

    private fun onSaveClicked() {
        // 3. Use a format
        AdsManager.onUserAction(this) { openResultScreen() }
    }
}
```

Three rules:

- **Set the values before `start()`.** The app ID in particular is read only once.
- **Call `start()` from a screen that stays open.** The consent form is shown on that Activity. If a splash screen calls `start()` and finishes straight away, the form has nowhere to appear.
- **Call everything from the main thread.**

If you don't set any IDs, the library uses Google's test IDs. That is safe for development but earns nothing.

## Configuration

All of these are variables on `AdsManager`.

| Variable | Default | What it does |
|---|---|---|
| `adsEnabled` | `true` | Master switch for all ads |
| `isPremium` | `false` | Set to `true` for paying users |
| `appOpenEnabled` | `true` | Switch for App Open ads only |
| `interstitialEvery` | `3` | Show an interstitial on every Nth user action |
| `skipNextAppOpen` | `false` | Skip App Open once, on the next return to the app |
| `appId` | Test ID | AdMob app ID (has a `~`) |
| `interstitialId` | Test ID | Interstitial ad unit ID (has a `/`) |
| `rewardedId` | Test ID | Rewarded ad unit ID |
| `appOpenId` | Test ID | App Open ad unit ID |
| `bannerId` | Test ID | Banner ad unit ID |
| `nativeId` | Test ID | Native ad unit ID |
| `onEvent` | `null` | Analytics callback, see [Analytics](#analytics) |

## Ad formats

### Splash screen

Shows one full-screen ad while your app opens. There are four variants:

| Variant | Full-screen ad | Banner | Google's guidance |
|---|---|---|---|
| `APP_OPEN` (default) | App Open | No | **Recommended** for app launch |
| `APP_OPEN_WITH_BANNER` | App Open | Yes | Advises against App Open on top of a banner |
| `INTERSTITIAL` | Interstitial | No | Interstitials on app launch are **disallowed** |
| `INTERSTITIAL_WITH_BANNER` | Interstitial | Yes | Interstitials on app launch are **disallowed** |

> **Use `APP_OPEN` in production.** The interstitial variants can lead to a policy violation on your AdMob account. Read [Disallowed interstitial implementations](https://support.google.com/admob/answer/6201362) and [App open ad guidance](https://support.google.com/admob/answer/9341964) before you release any other variant.

```kotlin
class SplashActivity : AppCompatActivity() {

    private var bannerView: AdView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        bannerView = AdsManager.showSplashAd(
            activity = this,
            variant = AdsManager.SplashVariant.APP_OPEN,
            bannerContainer = findViewById(R.id.splashBannerContainer), // only for the banner variants
            timeoutMillis = 8_000L, // this is the default
        ) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }

    override fun onDestroy() {
        bannerView?.destroy()
        super.onDestroy()
    }
}
```

`showSplashAd` calls `start()` for you. Set your IDs and switches before it.

**When the next screen opens.** The block runs exactly once:

| Situation | Next screen opens |
|---|---|
| The ad loads in time | After the user closes it |
| The ad isn't ready after 8 seconds | At 8 seconds |
| The load fails | Straight away |
| Premium, ads off or no consent | Straight away |
| The app is in the background at that moment | When the user comes back |
| The user leaves with Back | Never |

The timeout doesn't run out while the consent form is on screen. It starts again when the form closes.

**If the ad arrives late, it is kept:**

- **App Open** shows the next time the app comes to the foreground, if it is less than 4 hours old. This is automatic.
- **Interstitial** waits for up to 1 hour. `onUserAction` uses it on the next Nth action, or you can use it sooner:

```kotlin
// On the Home screen, at a natural break such as opening a tool
AdsManager.showInterstitialIfReady(this) {
    startActivity(Intent(this, EditorActivity::class.java))
}
```

This never makes a request, and the block always runs. Don't call it as soon as Home opens, because Google doesn't allow interstitials that appear without a user action.

**Also call `AdsManager.start(this)` in your main screen.** If the splash timed out before the consent form could appear, this shows it there. Calling it twice is safe.

**Choose the variant remotely:** `AdsManager.SplashVariant.from("app_open_with_banner")`. An unknown value gives `APP_OPEN`.

Don't put `android:noHistory="true"` on the splash Activity, because the ad opens on top of it.

### Interstitial

A full-screen ad between two steps. There are two ways to use it.

**Counter based.** Call `onUserAction` on every meaningful action, such as save, export or back. Put your next step inside the block:

```kotlin
saveButton.setOnClickListener {
    AdsManager.onUserAction(this) {
        startActivity(Intent(this, ResultActivity::class.java))
    }
}
```

The block always runs: after the ad closes, or immediately if there is no ad.

With `interstitialEvery = 3`:

| Action | What happens |
|---|---|
| 1 | Continues, no ad |
| 2 | Continues, ad loads in the background |
| 3 | Ad shows, then continues |
| 4 | Continues, no ad |
| 5 | Continues, ad loads in the background |
| 6 | Ad shows, then continues |

If the ad isn't ready on action 3, the user continues without waiting, and the library tries again on action 4.

**Load earlier.** If your user enters a flow that takes time and ends in an ad, start loading at the beginning of it:

```kotlin
override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AdsManager.preloadInterstitial()
}
```

This only loads the ad. It is still shown by `onUserAction`, when the counter reaches N.

> Use `interstitialEvery = 2` or higher. With `1` there is no earlier action to load on, so about every second action has no ad unless you call `preloadInterstitial()` yourself.

### Rewarded

The user chooses to watch an ad and gets something in return.

```kotlin
// Load when the reward button becomes visible, not at app start
override fun onResume() {
    super.onResume()
    AdsManager.preloadRewarded()
}

private fun onUnlockClicked() {
    if (AdsManager.isPremium) {
        unlockFeature()
        return
    }
    if (!AdsManager.isRewardedReady()) {
        AdsManager.preloadRewarded()
        Toast.makeText(this, "Ad is loading, please try again", Toast.LENGTH_SHORT).show()
        return
    }
    AdsManager.showRewarded(this) { earned ->
        if (earned) unlockFeature()
        AdsManager.preloadRewarded() // ready for next time
    }
}
```

`onResult` gives you:

- `true`: the user earned the reward.
- `false`: the user closed the ad early, the ad failed to show, or no ad was ready.

Give the reward only when the value is `true`.

### App Open

A full-screen ad when the user returns to your app. It is **automatic** after `start()`, with nothing to call.

- App goes to the background: an ad loads, if one isn't already waiting.
- App comes back: the ad shows, if it is ready.
- A fresh launch shows one only if you use the [splash screen](#splash-screen) with an App Open variant.
- It never appears on top of another full-screen ad from this library.

**Turn it off:**

```kotlin
AdsManager.appOpenEnabled = false
```

**Skip it once.** A file picker, share sheet or camera sends your app to the background, and an ad on return would annoy the user. Set the flag just before you open one:

```kotlin
AdsManager.skipNextAppOpen = true
filePicker.launch(arrayOf("application/pdf"))
```

Use this only when you really are leaving the app. If the app never goes to the background, the flag stays on and skips a later ad instead.

### Banner

A small ad that stays on screen. By default it fills the screen width, or you can pick a fixed size.

| Size | Dimensions | Google's name |
|---|---|---|
| `ADAPTIVE` (default) | Full screen width, height chosen by Google | Large anchored adaptive |
| `BANNER` | 320 x 50dp | `BANNER` |
| `SMALL` | 320 x 100dp | `LARGE_BANNER` |
| `MEDIUM` | 300 x 250dp | `MEDIUM_RECTANGLE` |

Google sets these dimensions, so other heights aren't possible. While a banner loads, a shimmering skeleton of its exact size shows in its place. Turn it off with `showSkeleton = false`. It needs a `FrameLayout` container. Use a [native ad](#native) if you need full control of the layout.

Layout:

```xml
<FrameLayout
    android:id="@+id/bannerContainer"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

Activity:

```kotlin
import com.google.android.libraries.ads.mobile.sdk.banner.AdView

private var adView: AdView? = null

override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    setContentView(R.layout.activity_main)
    adView = AdsManager.showBanner(
        activity = this,
        container = findViewById(R.id.bannerContainer),
        size = BannerAdSize.SMALL, // leave out for ADAPTIVE
    )
}

override fun onDestroy() {
    adView?.destroy()
    adView = null
    super.onDestroy()
}
```

- The container is hidden until an ad loads, so there is no empty gap.
- It is safe to call before the SDK is ready. The request waits until setup finishes.
- It returns `null` when ads are off or the user is premium.
- Keep the container full width, without padding. `ADAPTIVE` uses the full screen width, and a fixed banner doesn't show if its container is narrower than the banner.
- Fixed sizes are centred. This needs a `FrameLayout` container, as above.
- If a fixed size is wider than the screen, `ADAPTIVE` is used instead.
- Put `MEDIUM` inside scrolling content. At 250dp it is too tall to fix to the bottom of a phone screen.
- `BannerAdSize.from("small")` reads the size from Remote Config. An unknown value gives `ADAPTIVE`.
- The [splash](#splash-screen) banner always uses `ADAPTIVE`.
- With tabs, call it when the tab is selected, not when it is created.
- To reload in the same container, call `adView?.destroy()` before calling `showBanner` again.
- Set the refresh rate in AdMob, in the ad unit's settings.

### Native

An ad that matches your app's design. Pick a ready-made size, or use [your own layout](#your-own-layout).

```kotlin
private var nativeSlot: NativeAdSlot? = null

private fun showNativeAd() {
    nativeSlot?.destroy()
    nativeSlot = AdsManager.showNative(
        activity = this,
        container = binding.nativeContainer, // a FrameLayout in your screen
        size = NativeAdSize.SMALL,
        refreshIntervalMillis = 60_000L, // 0 or left out = no refresh
    )
}

override fun onDestroy() {
    nativeSlot?.destroy()
    super.onDestroy()
}
```

- `destroy()` also destroys the ads, so don't call `ad.destroy()` yourself.
- It returns `null` when ads are off or the user is premium.
- Use one slot per position, not one per row in a `RecyclerView`.

#### Sizes

| Size | Height | Shows |
|---|---|---|
| `BANNER` | 60dp | Icon, "Ad" badge, headline, button |
| `SMALL` | 90dp | As `BANNER` but larger, plus the star rating |
| `MEDIUM` (default) | 300dp | As `SMALL`, plus body text and an image or video |

- All sizes fill the width of the container. Make it at least **280dp** wide, without a fixed height.
- Heights never change, so a refresh doesn't move your content.
- Text shrinks to fit narrow screens and large system fonts. On Android 7 it ignores the system font size instead.
- The top right corner stays free for the AdChoices icon, which the SDK adds.
- Background and text colours come from your app's theme.

> **Turn off video for `BANNER` and `SMALL`.** They have no video area, and Google requires the video to be shown for video ads. In AdMob, turn off the **Video** media type for the ad unit in `nativeId`. Every native slot uses that one unit, so this also turns video off for `MEDIUM`.

**Change the look.** Define any of these names in your app, and your value replaces the library's:

| Resource | Default |
|---|---|
| `@color/nivora_cta_background`, `@color/nivora_cta_text` | Blue, white |
| `@color/nivora_badge_background`, `@color/nivora_badge_text` | Yellow, black |
| `@string/nivora_badge` | `Ad`. Translate it, but keep the meaning. |
| `@dimen/nivora_native_banner_height` | `60dp` |
| `@dimen/nivora_native_small_height` | `90dp` |
| `@dimen/nivora_native_medium_height` | `300dp`. Not below 295dp, or video ads stop serving. |

**Choose the size remotely:** `NativeAdSize.from("small")`. An unknown value gives `MEDIUM`.

#### Your own layout

**1. Layout**, `res/layout/item_native_ad.xml`. Every ad view must be inside `NativeAdView`, and the "Ad" label is required.

```xml
<com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
    xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="12dp">

        <TextView
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="Ad"
            android:textSize="12sp" />

        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">

            <ImageView
                android:id="@+id/adIcon"
                android:layout_width="40dp"
                android:layout_height="40dp"
                android:layout_marginEnd="12dp"
                android:contentDescription="@null" />

            <TextView
                android:id="@+id/adHeadline"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:textStyle="bold" />
        </LinearLayout>

        <TextView
            android:id="@+id/adBody"
            android:layout_width="match_parent"
            android:layout_height="wrap_content" />

        <com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
            android:id="@+id/adMedia"
            android:layout_width="match_parent"
            android:layout_height="180dp" />

        <Button
            android:id="@+id/adCta"
            android:layout_width="match_parent"
            android:layout_height="wrap_content" />
    </LinearLayout>
</com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView>
```

**2. Show it.** Instead of a `size`, pass a block that fills your layout. This example uses View Binding.

```kotlin
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd

private fun showNativeAd() {
    nativeSlot?.destroy()
    nativeSlot = AdsManager.showNative(
        activity = this,
        container = binding.nativeContainer,
        refreshIntervalMillis = 60_000L,
    ) { ad, parent -> bindNativeAd(ad, parent) }
}

// Runs for the first ad, and again for every refresh
private fun bindNativeAd(ad: NativeAd, parent: ViewGroup): View {
    val b = ItemNativeAdBinding.inflate(layoutInflater, parent, false)
    val adView = b.root

    // Tell the SDK which view is which
    adView.headlineView = b.adHeadline
    adView.bodyView = b.adBody
    adView.iconView = b.adIcon
    adView.callToActionView = b.adCta

    // Fill them. Any of these can be missing, so hide the empty ones.
    b.adHeadline.text = ad.headline
    b.adBody.text = ad.body
    b.adBody.isVisible = ad.body != null
    b.adCta.text = ad.callToAction
    b.adCta.isVisible = ad.callToAction != null
    b.adIcon.setImageDrawable(ad.icon?.drawable)
    b.adIcon.isVisible = ad.icon != null

    // Always last. This turns on clicks and impression tracking.
    adView.registerNativeAd(ad, b.adMedia)
    return adView
}
```

- Headlines must show at least 25 characters, buttons 15 and body text 90. If body text doesn't fit, leave it out.
- Always show the icon when the ad has one.
- Don't set your own click listeners on the ad views. The SDK handles clicks.

#### Loading skeleton

While the first ad loads, a grey copy of the layout with a moving shine shows in its place, so the screen doesn't jump when the ad arrives.

- It's on by default for the ready-made sizes. Turn it off with `showSkeleton = false`.
- It shows only before the first ad, never during a refresh.
- It's removed when the ad loads, when loading fails, or after 10 seconds without an ad.
- Change its colours with `@color/nivora_skeleton_bone` and `@color/nivora_skeleton_highlight`.
- For your own layout, pass `skeletonLayoutRes = R.layout.my_skeleton`. Put the grey shapes inside a `com.roviora.nivora.NivoraShimmerLayout`, and use `@drawable/nivora_skeleton_bone` as their background.

#### Auto-refresh

Works the same for every size and for your own layout.

| Setting | Default | Rule |
|---|---|---|
| `refreshIntervalMillis` | `0` (off) | Anything from 1 to 29,999 is raised to 30 seconds |
| `leadTimeMillis` | `5000` | At least 1 second, and always shorter than the interval |

With an interval of 35 seconds and a lead time of 5 seconds:

| Time | What happens |
|---|---|
| Ad loads | Nothing yet |
| 0 s: impression recorded | Countdown starts |
| 30 s | The next ad is requested |
| 35 s | Next ad ready: it replaces the current one, which is destroyed. Not ready: the current ad stays, and a new 35-second cycle starts. |

- An ad that arrives late is used at the end of the next cycle, without a second request.
- The timer stops when the slot is hidden or the app goes to the background. When the slot is visible again, the full countdown starts from the beginning.
- If the slot is scrolled off screen when the next ad is due, no request is made and a new cycle starts.
- If the first ad fails and refresh is on, the slot tries again after one interval.
- AdMob recommends keeping an ad on screen for **60 seconds or longer**. Shorter intervals can lower your fill rate.

#### Manual control

`loadNative` loads one ad and leaves everything else to you:

```kotlin
AdsManager.loadNative(this, onFailed = { /* hide the space */ }) { ad ->
   // Bind it yourself, and call ad.destroy() when you're done
}
```

## Firebase Remote Config

The library doesn't depend on Firebase. Your app reads the values and passes them in, so you can change ad behaviour without a Play Store update.

Suggested keys:

| Key | Type | Default |
|---|---|---|
| `ads_enabled` | Boolean | `true` |
| `ads_app_open_enabled` | Boolean | `true` |
| `ads_interstitial_every` | Number | `3` |
| `ads_splash_variant` | String | `app_open` |
| `ads_native_refresh_millis` | Number | `0` |
| `ads_native_size` | String | `medium` |
| `ads_banner_size` | String | `adaptive` |

```kotlin
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.remoteConfig

private fun startAds() {
   val rc = Firebase.remoteConfig
   val defaults = mapOf<String, Any>(
      "ads_enabled" to true,
      "ads_app_open_enabled" to true,
      "ads_interstitial_every" to 3L,
      "ads_splash_variant" to "app_open",
   )

   rc.setDefaultsAsync(defaults)
      .continueWithTask { rc.activate() } // use what the last launch fetched
      .addOnCompleteListener {
         if (isFinishing || isDestroyed) return@addOnCompleteListener

         AdsManager.adsEnabled = rc.getBoolean("ads_enabled")
         AdsManager.appOpenEnabled = rc.getBoolean("ads_app_open_enabled")
         AdsManager.interstitialEvery = rc.getLong("ads_interstitial_every").toInt()
         // Without a splash ad, call AdsManager.start(this) here instead
         bannerView = AdsManager.showSplashAd(
            activity = this,
            variant = AdsManager.SplashVariant.from(rc.getString("ads_splash_variant")),
            bannerContainer = findViewById(R.id.splashBannerContainer),
         ) { openMainScreen() }

         rc.fetch() // new values apply on the next launch
      }
}
```

Where you call `showNative`, read `ads_native_refresh_millis` with `rc.getLong(...)` and `ads_native_size` with `NativeAdSize.from(rc.getString(...))`. Read `ads_banner_size` the same way, with `BannerAdSize.from(...)`. Add these keys to `defaults` too. This doesn't make the user wait for the network. New values apply one launch after they are fetched. You can also send ad unit IDs this way, using `rc.getString(...)`.

## Premium users

```kotlin
// At launch, before start()
AdsManager.isPremium = billing.hasPremium()
AdsManager.start(this)

// Right after a purchase
AdsManager.isPremium = true
adView?.destroy()
adView = null
binding.bannerContainer.isVisible = false
nativeSlot?.destroy()
nativeSlot = null

// If premium ends, or ads are switched on later in the session
AdsManager.isPremium = false
AdsManager.start(this) // safe to call again
```

Banners and native ads already on screen are yours to remove. For rewarded features, give premium users the reward directly, as the [Rewarded](#rewarded) example does.

## Consent and privacy

`start()` asks Google's UMP SDK whether consent is needed, shows the form if it is, and sets up ads only when requests are allowed. If consent was given in an earlier session, ads start right away.

**Create the message first.** In AdMob, open **Privacy & messaging** and publish a message for your app. Without one, there is no form to show.

**Add a privacy options button.** Some users must be able to change their choice later. The library doesn't include this, so add it to your settings screen:

```kotlin
import com.google.android.ump.ConsentInformation
import com.google.android.ump.UserMessagingPlatform

val info = UserMessagingPlatform.getConsentInformation(this)

privacyButton.isVisible = info.privacyOptionsRequirementStatus ==
        ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

privacyButton.setOnClickListener {
   UserMessagingPlatform.showPrivacyOptionsForm(this) { error ->
      error?.let { Log.w("Consent", it.message) }
   }
}
```

**Test the form from outside Europe.** Inside `AdsManager.start()`, temporarily replace `ConsentRequestParameters.Builder().build()` with the code below. The hashed device ID is printed in Logcat.

```kotlin
val debug = ConsentDebugSettings.Builder(activity)
   .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA)
   .addTestDeviceHashedId("YOUR_HASHED_DEVICE_ID")
   .build()

ConsentRequestParameters.Builder().setConsentDebugSettings(debug).build()
```

To see the form again, call `UserMessagingPlatform.getConsentInformation(this).reset()`. Remove both before release.

## Analytics

```kotlin
AdsManager.onEvent = { event, format ->
   Firebase.analytics.logEvent("ad_$event") {
      param("ad_format", format)
   }
}
```

`format` is one of `interstitial`, `rewarded`, `app_open`, `banner` or `native`.

| Event | Meaning | Sent for |
|---|---|---|
| `requested` | A load request was sent | All |
| `loaded` | An ad arrived | All |
| `load_failed` | No ad arrived | All |
| `shown` | The ad was displayed (impression) | Interstitial, rewarded, App Open, native (`showNative` only) |
| `show_failed` | The ad was ready but couldn't display | Interstitial, rewarded, App Open |
| `show_miss` | It was time to show, but no ad was ready | Interstitial, rewarded |

Useful numbers:

- **Show rate** = `shown` / `loaded`
- **Match rate** = `loaded` / `requested`
- A high `show_miss` means ads load too late. Call the preload function earlier.

The same events appear in Logcat under the tag `AdsManager`.

## Meta mediation (optional)

Meta Audience Network can compete for your ad slots through AdMob. The adapter is already in the library, so no code or Gradle changes are needed.

1. Create your placements in Meta's Monetization Manager.
2. In AdMob, open **Mediation**, create a group and add Meta as a **bidding** source. Meta doesn't support waterfall.
3. In AdMob's **Privacy & messaging**, add Meta to the ad partners list for the European and US state messages.

Meta supports interstitial, rewarded, banner and native here. **App Open isn't on its list of supported formats**, so that format uses the other AdMob sources.

## API reference

| Function | Use |
|---|---|
| `start(activity)` | Runs consent and SDK setup. Safe to call again. |
| `showSplashAd(activity, variant, bannerContainer, timeoutMillis) { }: AdView?` | Splash screen ad. The block opens your next screen, exactly once. |
| `SplashVariant.from(key)` | Turns a Remote Config string into a variant. |
| `onUserAction(activity) { }` | Counts an action and shows an interstitial on every Nth one. The block always runs. |
| `showInterstitialIfReady(activity) { }` | Shows a waiting interstitial. Never makes a request. The block always runs. |
| `preloadInterstitial()` | Loads an interstitial early. |
| `preloadRewarded()` | Loads a rewarded ad. |
| `isRewardedReady(): Boolean` | Whether a fresh rewarded ad is waiting. |
| `showRewarded(activity) { earned -> }` | Shows the rewarded ad and reports the result. |
| `showBanner(activity, container, size): AdView?` | Adds and loads a banner. Destroy the returned view yourself. |
| `BannerAdSize.from(key)` | Turns a Remote Config string into a banner size. |
| `showNative(activity, container, size, refreshIntervalMillis, leadTimeMillis): NativeAdSlot?` | Native ad in a ready-made size, with optional refresh. Call `destroy()` on the result. |
| `showNative(activity, container, refreshIntervalMillis, leadTimeMillis) { ad, parent -> }: NativeAdSlot?` | The same, in your own layout. |
| `NativeAdSize.from(key)` | Turns a Remote Config string into a size. |
| `loadNative(activity, onFailed) { ad -> }` | Loads one native ad. Destroy it yourself. |

App Open has no function. It is controlled by `appOpenEnabled` and `skipNextAppOpen`.

## Behaviour to know about

- **Preload calls made before setup finishes are ignored.** `preloadInterstitial()` and `preloadRewarded()` do nothing until the SDK is ready. Banner and native requests are queued instead.
- **Early actions aren't counted.** `onUserAction` just continues until the SDK is ready.
- **The action counter is kept in memory.** It starts again from 0 when the app process restarts, and there is no reset function.
- **Switching ads off mid-session** stops new requests, interstitials, App Open and native refresh, even for ads that are already loaded. Two things are left to you: remove banners and native ads already on screen, and check your flags before `showRewarded`, because a loaded rewarded ad can still show.
- **`showInterstitialIfReady` resets the counter** when it shows an ad, so the next `onUserAction` interstitial is a full N actions away.
- **There is no time limit between ads.** An interstitial and an App Open ad can appear close together.
- **A banner click can lead to an App Open ad.** The click opens another app, so coming back counts as a return to your app.

## Troubleshooting

| Problem | Likely cause |
|---|---|
| `Module was compiled with an incompatible version of Kotlin` | The app's Kotlin is older than 2.1. Update it. |
| `Could not find ...nivora` | The tag doesn't exist, the JitPack build failed (open its log on jitpack.io), or Step 1 is missing. |
| A change to the library doesn't appear | The app still uses the old version number, or you moved an existing tag. Always make a new one. |
| `Duplicate class com.google.android.gms.ads...` | The old `play-services-ads` is still included. See [Step 3](#step-3-remove-the-old-ads-sdk). |
| No ads and no `requested` in Logcat | Consent isn't complete, `start()` wasn't called, or `adsEnabled` / `isPremium` is blocking. |
| `Consent update FAILED` in Logcat | No internet, a missing manifest app ID, or no published message in AdMob. |
| `load_failed` with your own IDs, but test IDs work | The ad unit is new, the app isn't approved yet, or there is no ad available. |
| The interstitial never shows | The counter hasn't reached N, or `show_miss` is logged because loading was too slow. |
| The rewarded ad is never ready on the first screen | `preloadRewarded()` ran before setup finished. Call it again on tap, as in the example. |
| No App Open ad at launch | Expected without a [splash screen](#splash-screen) ad. |
| The splash always waits 8 seconds | The ad is slow to load. Check Logcat for `requested` without `loaded`. |
| A native ad never refreshes | `refreshIntervalMillis` is `0`, or no `shown` event is logged, so the countdown hasn't started. |
| A fixed-size banner doesn't appear | Logcat says `Not enough space to show ad`: the container is too narrow or has padding. |
| The banner doesn't appear | The container's parent is hidden, or the load failed. Check Logcat. |

Filter Logcat by `AdsManager` to see every event.

## Release checklist

- [ ] Replace all test IDs in your code with your own
- [ ] Replace the test app ID in the manifest, and match it to `AdsManager.appId`
- [ ] Never click your own live ads. Add your phone as a test device in AdMob.
- [ ] Use the `APP_OPEN` splash variant, or review the policy notes in [Splash screen](#splash-screen)
- [ ] If you use the `BANNER` or `SMALL` native size, turn off video for that ad unit in AdMob
- [ ] Publish a consent message in AdMob
- [ ] Add the privacy options button to settings
- [ ] Publish `app-ads.txt` on your developer website
- [ ] In Play Console, declare that the app contains ads and fill in the Data safety and Advertising ID forms
- [ ] Remove any consent debug code
- [ ] Test a release (minified) build, not only debug

## Publishing the library (maintainer)

```
Nivora/
  nivora/        the library (the only code your apps use)
  app/           demo app for testing it
  jitpack.yml    tells JitPack how to build it
```

Coordinates: `com.github.YOUR_GITHUB_USERNAME.Nivora:nivora:VERSION`. Package: `com.roviora.nivora`.

### Release a new version

1. Change the code in `nivora/` and test it with the demo app.
2. Check that it builds: `./gradlew :nivora:publishToMavenLocal` (on Windows, `.\gradlew.bat`).
3. Commit and push, then tag it:

   ```bash
   git tag 1.0.1
   git push origin 1.0.1
   ```

4. Open `https://jitpack.io/#YOUR_GITHUB_USERNAME/Nivora` and press **Get it** next to the tag. The first build takes a few minutes. Copy the dependency line it shows.
5. Change the version number in each app and release the app.

**Never reuse or move a tag.** JitPack keeps the first build, so apps would get old code.

| Change | Version |
|---|---|
| Bug fix | `1.0.0` to `1.0.1` |
| New feature, old code still works | `1.0.1` to `1.1.0` |
| Apps must change their code | `1.1.0` to `2.0.0` |

### Test library changes in a real app without releasing

Put this at the end of the **app's** `settings.gradle.kts`, with the path to your library folder:

```kotlin
if (providers.gradleProperty("localNivora").orNull == "true") {
   includeBuild("../Nivora") {
      dependencySubstitution {
         substitute(module("com.github.YOUR_GITHUB_USERNAME.Nivora:nivora")).using(project(":nivora"))
      }
   }
}
```

Add `localNivora=true` to `gradle.properties` in your user folder's `.gradle` directory, and sync. The app now builds straight from your local library code. Set it to `false` to use the released version. Both projects need the same Android Gradle Plugin version.

### Keep private things out of the repo

- **`local.properties`** has paths from your PC. It must be in `.gitignore`.
- **Real ad IDs** belong in each app. The library keeps Google's test IDs.
