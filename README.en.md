<div align="center">

<img src="app/src/main/res/drawable-nodpi/ic_app_icon.png" width="150" height="150" alt="HyperTune Logo" />

# HyperTune

### Fine-tune Dolby Atmos on your Android device and make the sound your own

[简体中文](README.md) · English · [日本語](README.ja.md) · [Русский](README.ru.md) · [Deutsch](README.de.md)

[![License: AGPL v3](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)

</div>

---

## What is HyperTune?

Many Android phones support Dolby Atmos, but offer only a limited number of sound settings. Pre-made configurations shared online may not work well on your device or match the way you like your audio to sound.

**HyperTune puts sound tuning in your hands.**

It turns Dolby audio settings that are normally difficult to understand into clear switches and sliders. You can adjust dialogue, vocals, bass, surround effects, and the equalizer to suit your preferences instead of relying on someone else's preset.

HyperTune is not tied to a particular phone brand. Your device must support Dolby Atmos and meet the requirements below.

## What can you adjust?

HyperTune has three main sections:

| Section | What you can do |
|:---|:---|
| **Equalizer** | Adjust a 10-band equalizer. Tune the left and right channels separately or together, and keep different settings for the phone speaker and headphones. |
| **Sound Effects** | Adjust dialogue and vocal enhancement, background audio, bass, virtual bass, surround effects, and volume-related options. |
| **About** | Check device status, manage backups and restore settings, and open project-related pages. |

### Main features

- **Visual sound tuning**: Adjust audio effects with switches and sliders. You do not need to edit configuration files manually.
- **Listening profiles**: If your phone provides profiles such as Dynamic, Movie, or Music, you can switch between them and tune each one.
- **Separate speaker and headphone settings**: Each output mode can keep its own sound effects and equalizer settings.
- **Unified settings**: Optionally use one set of settings across all profiles for a selected output mode.
- **10-band equalizer**: Tune different frequency bands and adjust the left and right channels independently.
- **Device-aware options**: HyperTune reads the options available on your phone and displays settings that are actually present. Available controls may differ by device.
- **Backup and restore**: The original audio configuration is backed up when first read. You can use the app to restore it later.
- **Share configurations**: Export your tuning settings or import settings shared by others. Only import files from sources you trust.
- **Complete removal**: The app's removal function can remove HyperTune and its related settings.

## Requirements

**Root access is required. HyperTune cannot work on a device that has not been rooted.**

Your device must meet these requirements:

- **Device**: An Android device with Dolby Atmos support and the corresponding Dolby configuration files.
- **Android version**: Android 13 through Android 16.
- **Root access**: Root must be installed and HyperTune must be granted permission.
- **Root manager**:
  - Magisk (including Alpha and Delta): normally requires no additional component.
  - KernelSU or APatch: requires an additional component for mounting modules, such as [NoMount](https://github.com/maxsteeel/nomount).

HyperTune is not limited to a specific brand, but that does not guarantee compatibility with every Dolby Atmos device. Actual support depends on the Dolby configuration included in the device's system.

## Installation and use

1. Install HyperTune and grant it Root access when prompted by your Root manager.
2. On the first launch, the app checks whether your device meets the requirements.
3. Open **About → Backup & Restore** and make sure the original configuration has been backed up.
4. Adjust the options you want in **Equalizer** or **Sound Effects**.
5. Open the top menu and select **Write Configuration**.
6. **Restart your device for the new audio settings to take effect.**

For your first try, change only one or two settings. Write the configuration, restart, and listen before making further adjustments.

If you do not hear a difference after restarting, try restarting once more and check again.

## Important notes

- Changing system audio settings requires Root access and involves risk. Understand the possible consequences before using the app.
- **Make sure the original configuration is backed up before making changes.** If something goes wrong, try the **Restore Original** function.
- Dolby configurations differ between devices, so available options and actual results may vary.
- Configurations shared by other users may not suit your device. Check that the source is trustworthy before importing them.
- This project does not guarantee that it will work on every device or deliver a particular sound quality.
- You are responsible for any device problems, audio issues, data loss, or warranty consequences resulting from use of this project.
- “Dolby Atmos” and related marks are trademarks of Dolby Laboratories. This project is not affiliated with, authorized by, or endorsed by Dolby.

## FAQ

**Why did my changes not take effect?**

You must restart your device after writing the configuration. Make sure the write operation completed, then restart. If there is still no change, try restarting once more.

**Why are some sound options missing on my phone?**

Dolby features vary between devices. HyperTune displays options based on the configuration available on your phone, so your screen may differ from another user's.

**Can I use HyperTune without Root?**

No. Root access is required to read and apply the system's Dolby audio configuration.

**Can I undo my changes?**

The app backs up the original configuration when it first reads it. Make sure the backup exists, then use **Restore Original** if needed.

---

## Development and building

This section is for contributors and users who want to build the app themselves. You can skip it if you only want to use HyperTune.

### Build the app

Install Git, an Android development environment, and the JDK, then run:

```bash
git clone https://github.com/Reid-xy/HyperTune.git
cd HyperTune
./gradlew assembleRelease
```

The APK is generated at:

```text
app/build/outputs/apk/release/app-release.apk
```

The current Release build uses the Debug signing key for convenient installation and testing. It is not a production release signature. Configure your own signing key for an official release.

### Run tests

```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
```

The project includes unit tests for configuration reading and writing, configuration import and export, update checks, and related scripts.

### Project structure

```text
HyperTune/
├── app/                       # Main application
│   └── src/
│       ├── main/              # App code, UI, and resources
│       └── test/              # Tests and test samples
├── docs/
│   └── DEVELOPMENT_STORY.md   # Development conversation record
├── LICENSE                    # Open-source license
└── README.md
```

## How was this project made?

HyperTune was created through many rounds of collaboration between the author and an AI coding assistant. The author described ideas and requirements, checked the results, and reported issues; the AI helped write and revise the code.

The project includes a record of 36 key development conversations, covering the ideas, changes, and results at each stage:

[Read the development story](docs/DEVELOPMENT_STORY.md)

The record preserves real discussions, problems, and iterations, and may be useful to anyone interested in building a project with AI.

## Acknowledgements

Thanks to the developers of these open-source projects:

- HyperIsland — UI design reference
- [HyperCeiler](https://github.com/ReChronoRain/HyperCeiler) — reference for page layouts and setup flow
- HyperLight — ideas for device support and module design
- [Miuix](https://github.com/yukonggao/miuix) — UI components
- [Jetpack Compose](https://developer.android.com/jetpack/compose) — Android UI toolkit
- Everyone contributing to the Android Root and related open-source ecosystems

## License

HyperTune is open source under the **[AGPL-3.0](LICENSE)** license.

<div align="center">

Made with ☕ and many AI conversations by **清高的泡泡**

</div>
