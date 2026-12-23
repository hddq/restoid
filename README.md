# Restoid
All-in-one encrypted, deduplicated Android data backup powered by [`restic`](https://github.com/restic/restic/).

[![F-Droid Downloads](https://img.shields.io/badge/dynamic/json?url=https%3A%2F%2Fraw.githubusercontent.com%2Fhddq%2Frestoid%2Frefs%2Fheads%2Ffdroid-stats%2Ffdroid-downloads.json&query=%24.total_downloads&logo=fdroid&label=F-Droid%20downloads)](https://f-droid.org/packages/io.github.hddq.restoid)
[![GitHub Downloads](https://img.shields.io/github/downloads/hddq/restoid/total?logo=github&label=GitHub%20downloads)](https://github.com/hddq/restoid/releases)
[![GitHub Sponsors](https://img.shields.io/github/sponsors/hddq?logo=githubsponsors&label=Sponsor)](https://github.com/sponsors/hddq)
[![Liberapay](https://img.shields.io/liberapay/patrons/hddq.svg?logo=liberapay)](https://liberapay.com/hddq/)

Restoid is a free, open-source backup app for Android built on restic. Backups are encrypted, deduplicated, and stored in a standard restic repository that you can open on any computer with the `restic` CLI.

## 📥 Download

<p align="center">
  <a href="https://f-droid.org/packages/io.github.hddq.restoid"><img src="assets/badges/get-it-on-fdroid.png" alt="Get it on F-Droid" height="40"></a>&nbsp;
  <a href="https://github.com/hddq/restoid/releases"><img src="assets/badges/get-it-on-github.svg" alt="Get it on GitHub" height="40"></a>&nbsp;
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22io.github.hddq.restoid%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fhddq%2Frestoid%22%2C%22author%22%3A%22hddq%22%2C%22name%22%3A%22Restoid%22%2C%22additionalSettings%22%3A%22%7B%5C%22apkFilterRegEx%5C%22%3A%5C%22app-standard-.%2A%5C%5C%5C%5C.apk%5C%22%2C%5C%22autoApkFilterByArch%5C%22%3Atrue%7D%22%7D"><img src="assets/badges/get-it-on-obtainium.png" alt="Get it on Obtainium" height="40"></a>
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

**What you can back up**
* **Apps** (root or Shizuku): APK, OBB and permissions with Shizuku; add app data, external/media data, SSAID, network policy, system app data and optional [SoftKeystore](https://github.com/hddq/SoftKeystore) keys with root.
* **Per-app exclusions**: skip chosen files and folders inside an app, such as a messenger's media cache, while keeping its databases and settings.
* **Keystore warnings** (root, Android 12+): apps whose data is encrypted with Android Keystore keys get a warning icon when you back up or restore their data, because that data may not work on a new device or in another user profile.
* **Files**: any folder on your device, such as photos, documents or downloads.
* **Personal data**: contacts, call logs, SMS and MMS, calendars and wallpapers.
* **System data** (root or Shizuku): Health Connect (Android 16+), Android settings and Wi-Fi networks.

**Where backups go**
* Internal storage, SD card or USB drive
* SFTP, REST server and S3-compatible storage (MinIO, Garage, Backblaze B2, Cloudflare R2, Wasabi)
* Google Drive, OneDrive, Dropbox, WebDAV, Nextcloud and dozens more through built-in [`rclone`](https://rclone.org/)

**How it works**
* Only changed data is uploaded, and snapshots share storage.
* Presets and schedules run backups automatically, optionally only while charging or on unmetered networks.
* Restore everything, or just one app's data, one folder or your messages.
* Retention policies and repository checks keep the repository healthy.
* No lock-in: browse, `restic mount` or restore your snapshots on Linux, macOS or Windows without your phone.
* No ads, analytics or tracking.

## ⚠️ Limitations

* **Android Keystore**: Apps that encrypt their local data with Android's hardware-backed Keystore cannot be restored across a clean flash or to a new device. Those keys never leave the device's secure hardware, so the encrypted data cannot be decrypted by any backup app or tool—this is an Android platform limitation, not a Restoid bug. Restoid flags affected apps with a warning icon in the app list. If you want to back up and restore Keystore keys with Restoid, pair it with the optional [SoftKeystore](https://github.com/hddq/SoftKeystore) root module, which stores newly created Keystore keys for selected apps in software instead of hardware. Without it:
  * **Banking and similar security-focused apps** will simply require you to log in again after a restore.
  * **Encrypted messengers** (such as Signal and similar apps) should be configured to create local backups/database exports in their own app settings; you can then include that backup folder in Restoid's **Files** backup.

## 🤝 How to Contribute

If you find a bug, have a feature request, or want to help clean up the code, please:

1.  **Open an issue** to discuss the change.
2.  Fork the repository and submit a pull request.

All contributions are welcome!

## 🌐 Translations

Translations are managed on [Crowdin](https://crowdin.com/project/restoid) and synced to this repository automatically.

<a href="https://crowdin.com/project/restoid"><img src="https://badges.crowdin.net/restoid/localized.svg" alt="Translation status"></a>

## ❤️ Support

Restoid is free and open-source with no ads or tracking. If you find it useful and want to support its development, you can donate via:

* [GitHub Sponsors](https://github.com/sponsors/hddq)
* [Liberapay](https://liberapay.com/hddq/)

## 📜 License

This project is licensed under the **GNU General Public License v3.0**. See the `LICENSE` file for details.
