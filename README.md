# Restoid
All-in-one encrypted, deduplicated Android data backup powered by [`restic`](https://github.com/restic/restic/).

[![F-Droid Downloads](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fraw.githubusercontent.com%2Fkitswas%2Ffdroid-metrics-dashboard%2Frefs%2Fheads%2Fmain%2Fprocessed%2Ftotal%2Fio.github.hddq.restoid.json&query=%24.total_downloads&logo=fdroid&label=F-Droid%20downloads)](https://f-droid.org/packages/io.github.hddq.restoid)
[![GitHub Downloads](https://img.shields.io/github/downloads/hddq/restoid/total?logo=github&label=GitHub%20downloads)](https://github.com/hddq/restoid/releases)

Restoid is a modern, privacy-focused backup solution for Android powered by the robust, open-source restic engine. Keep your apps, data, contacts, call logs, photos, and documents safe with enterprise-grade encryption and lightning-fast, space-saving deduplication.

Whether you want to back up photos to a home NAS, store encrypted snapshots in the cloud, or preserve full app data on a rooted device, Restoid gives you complete control without trackers, ads, or proprietary lock-in.

## 📥 Download

<p align="center">
  <a href="https://f-droid.org/packages/io.github.hddq.restoid"><img src="assets/badges/get-it-on-fdroid.png" alt="Get it on F-Droid" height="40"></a>&nbsp;
  <a href="https://github.com/hddq/restoid/releases"><img src="assets/badges/get-it-on-github.svg" alt="Get it on GitHub" height="40"></a>&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://app/%7B%22id%22%3A%22io.github.hddq.restoid%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fhddq%2Frestoid%22%2C%22author%22%3A%22hddq%22%2C%22name%22%3A%22Restoid%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22app-standard-.%2A%5C%5C%5C%5C.apk%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D"><img src="assets/badges/get-it-on-obtainium.png" alt="Get it on Obtainium" height="40"></a>
</p>

<p align="center">
  Official F-Droid updates may be delayed. For instant updates directly from CI, <a href="https://fdroid.link/#https://fdroid.hddq.org/repo?fingerprint=A0B4263C095D99C34423F4171D458930CD4167C154A79D38DFC9F6EC0925A595">add the custom repository</a>
</p>

## 📸 Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Restoid app screenshot 1" width="32%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Restoid app screenshot 2" width="32%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Restoid app screenshot 3" width="32%" />
</p>

<details>
  <summary>More screenshots</summary>

  <p align="center">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Restoid app screenshot 4" width="32%" />
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Restoid app screenshot 5" width="32%" />
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6.png" alt="Restoid app screenshot 6" width="32%" />
  </p>

  <p align="center">
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7.png" alt="Restoid app screenshot 7" width="32%" />
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8.png" alt="Restoid app screenshot 8" width="32%" />
    <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9.png" alt="Restoid app screenshot 9" width="32%" />
  </p>
</details>

## ✨ Features

* ⚡ **Blazing Fast & Deduplicated**: Content-defined deduplication uploads only unique changed blocks, making subsequent backups blazingly fast and drastically more efficient than traditional `tar.gz` archives.
* 🔒 **Zero-Knowledge Encryption**: All snapshots are encrypted with `restic` using state-of-the-art cryptography. Your encryption keys remain under your control.
* ☁️ **Flexible Storage Backends**: Store backups on local storage (internal memory, SD card, USB OTG), natively over the network (SFTP/SSH, REST server, and Amazon S3-compatible object storage like Garage, MinIO, Wasabi, Cloudflare R2, or Backblaze B2), or across dozens of cloud providers and protocols (such as Google Drive, OneDrive, Dropbox, WebDAV, Nextcloud, pCloud, and more) via built-in [`rclone`](https://rclone.org/) support using your `rclone.conf`.
* 📱 **Full App & Data Backup (Root Required)**: Selectively back up installed user applications with granular control: APKs, app user data, device-protected data, and external/OBB storage, with path-level exclusions inside app data so you can skip large caches or re-downloadable media while keeping core databases and settings.
* 📁 **Custom Files & Media**: Back up personal folders and files (DCIM, Documents, Downloads, or any directory) without requiring root.
* 👤 **Contacts & Call Logs**: Back up and restore your contacts (including groups and photos) and call logs without requiring root; backups can run manually or on automated schedules.
* ❤️ **Health Connect (Root or Shizuku Required, Android 16+)**: Lossless backup and live restore of Health Connect data without rebooting or relying on cloud storage providers.
* ⚙️ **Android Settings & Wi-Fi Networks (Root or Shizuku Required)**: Back up and restore categorized Android system settings and saved Wi-Fi networks.
* ⏰ **Automated Schedules**: Set up recurring backups with customizable intervals and smart trigger constraints (charging only, unmetered Wi-Fi).
* 🔄 **Surgical & Safe Restore**: Restore entire apps or specific parts (like app data without overwriting the installed APK), custom directories, or device data (contacts, call logs, Android settings, Wi-Fi networks, and Health Connect), with downgrade protection to prevent version conflicts.
* 🔓 **Zero Vendor Lock-in**: Restoid uses the standard, native `restic` repository format. You can always access, inspect, mount (`restic mount`), or restore your data on any computer (Linux, macOS, Windows) using the official `restic` CLI—no proprietary container or phone required.
* 🧹 **Maintenance & Repository Health**: Automated snapshot retention policies (prune old snapshots by day, week, month), repository integrity checks, and stale lock management.
* 🎨 **Material 3 Expressive UI**: Built with modern Jetpack Compose and Material 3 Expressive design, featuring dynamic theming, smooth animations, and edge-to-edge layout.
* 🛡️ **100% Free & Open Source**: Licensed under GPLv3 with zero analytics, telemetry, or third-party tracking.

## ⚠️ Requirements

* **Root & Shizuku Access (Optional)**: Root access is only required to back up installed apps and their private data. Root or Shizuku is required for Health Connect (Android 16+), Android settings, and Wi-Fi networks. Custom folders, photos, documents, contacts, and call logs can be backed up completely without root or Shizuku.
* **Android Version**: Minimum SDK 29 (Android 10), with SDK 37 (Android 17) recommended.

## 🤝 How to Contribute

If you find a bug, have a feature request, or want to help clean up the code, please:

1.  **Open an issue** to discuss the change.
2.  Fork the repository and submit a pull request.

All contributions are welcome!

## 🌐 Translations

Translations for Restoid are managed via Crowdin. If you'd like to help translate the app into your language, [please visit the project page](https://crowdin.com/project/restoid).

<a href="https://crowdin.com/project/restoid"><img src="https://badges.crowdin.net/restoid/localized.svg" alt="Translation status"></a>

### 🌍 How to contribute translations:

- Create an account on [Crowdin](https://crowdin.com/) (if you don't already have one).
- Join the Restoid project, pick a language, and translate strings using Crowdin's web editor.
- Translated strings are automatically synchronized with the repository via GitHub Actions.

## 📜 License

This project is licensed under the **GNU General Public License v3.0**. See the `LICENSE` file for details.
