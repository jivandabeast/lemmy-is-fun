<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="LIF icon">

# LIF

A fast, compact Android app for [Lemmy](https://join-lemmy.org), written in Kotlin with Jetpack Compose.

LIF follows the way RIF, a much-missed Reddit reader, worked: a dense list of posts, comment buttons that jump through a thread, and nothing in the way. It is written from scratch and contains none of RIF's code or artwork. "LIF" is a working title.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="24%" alt="Post list">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="Comments">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="24%" alt="A selected comment in the dark theme">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="24%" alt="Cards">
</p>

## Features

- **Reading:** compact list or cards, threaded comments with previous, next, parent and child buttons, zoomable pictures, video, search, and light, dark and all-black themes. The main feed keeps your place between launches.
- **Taking part:** vote, save, hide, subscribe, reply, edit, delete, report and block, with an inbox for replies, mentions and private messages.
- **Accounts:** several at once, on any mix of servers, with two-factor login. You can also browse as a guest.
- **Discover:** communities from the servers you choose, in one list. Look around a community on its own server before subscribing.

## Status

LIF is at an early stage. You can't yet write new posts, message someone who hasn't written to you first, or manage your blocks in one list. The full list of what is done and planned is in [docs/feature-parity.md](docs/feature-parity.md).

It needs Android 8.0 or later, and has been tested against Lemmy 0.19.22.

## Privacy

There are no ads, analytics or trackers. LIF connects to the Lemmy servers you choose, to the sites that host the pictures, videos and links you view, and, in Discover, to the servers you switch on there. Your password isn't stored. The login token is encrypted with a key that stays on the device, and is left out of cloud backups on Android 12 and later.

## Building

You need JDK 17 or later and the Android SDK (platform 37.1).

```sh
./gradlew :app:assembleDebug
```

The app will be in `app/build/outputs/apk/debug/`. `app` holds the interface, and `lemmy` is a plain Kotlin module that talks to Lemmy servers.

## Testing

```sh
./gradlew test lintDebug
```

`dev/test-server.sh start` runs a private Lemmy server on your computer (it needs [Podman](https://podman.io)) and fills it with test data. Then run the server tests with:

```sh
LEMMY_TEST_SERVER=localhost:8536 ./gradlew :lemmy:test --rerun
```

## How it is made

Most of the code is written with Claude, an AI coding assistant, directed and tested by the maintainer. The icon began as an AI-generated image and was redrawn as a vector.

## License

[GNU General Public License v3.0](LICENSE). LIF is an independent project, not affiliated with RIF, Reddit or Lemmy.
