# Insular

Isolate your big brother app.

This is a fork based on the excellent [Island](https://github.com/oasisfeng/island). Extra credit to [Shelter](https://github.com/PeterCxy/Shelter) which inspired me to make the completely FLOSS fork of Island.

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.svg"
    alt="Get it on F-Droid"
    height="80">](https://f-droid.org/packages/com.oasisfeng.island.fdroid)
[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on-zh-cn.svg"
    alt="下载应用，请到 F-Droid"
    height="80">](https://f-droid.org/packages/com.oasisfeng.island.fdroid)

## This fork: Dhizuku + Hail

This branch (`dhizuku-hail`) adds two things on top of Insular:

### 1. Device owner via [Dhizuku](https://github.com/iamr0s/Dhizuku)

Insular's Mainland features (freezing, suspending and managing apps outside the work profile, a.k.a. "God mode") normally need Insular itself to be the device owner. With this fork, Insular can **borrow the device owner privilege shared by Dhizuku** instead.

* **Settings → General → "Manage Mainland with Dhizuku"**: turn it on and approve Insular in Dhizuku's prompt.
* On a device where Dhizuku is already the device owner, setup no longer stops at "device is managed by Dhizuku". It offers a **Use Dhizuku** button instead.
* How it works: `DhizukuOwner` makes a `DevicePolicyManager` with Dhizuku's package identity and swaps its `IDevicePolicyManager` binder for one wrapped by `Dhizuku.binderWrapper()`. `DevicePolicies` uses that manager with Dhizuku's admin component in the owner user. All existing call sites keep working unchanged.
* Safety:
  * If Insular is itself the device owner, that always takes priority over Dhizuku.
  * "Deactivate" in Dhizuku mode only turns Dhizuku mode off. It never clears the device owner or removes Dhizuku's admin.
  * The restrictions provider and delegated scopes register Insular's own components, so they are only set up when Insular is the real owner.
* Not covered: silent installs and device-owner provisioning still need Insular to be the real device owner. They go through `PackageInstaller` and provisioning, not `DevicePolicyManager`.

### 2. Auto-freeze with [Hail](https://github.com/aistra0528/Hail), replacing Greenify

Greenify is gone. **"Auto-freeze with Hail"** in an app's menu sets up the app for Hail:

* **Apps in Island**: install Hail *inside* Island (or "Clone" it in from Mainland) and set its working mode to **Island – Hide**. Hail then decides *when* to freeze (e.g. after screen-off, tags, tiles), and Insular, as profile owner, does the freezing through its `com.oasisfeng.island.action.FREEZE` API.
  * Insular grants Hail the `FREEZE_PACKAGE` / `SUSPEND_PACKAGE` permissions automatically, both when Hail is installed in Island and when you use the action.
* **Apps in Mainland**: Hail freezes them itself in its **Dhizuku** mode.
* The action opens Hail's per-app sheet in the right user. Tap **Freeze** there to add the app to Hail's list.
* Hail finds Insular by its package name `com.oasisfeng.island.fdroid`, so build the **F-Droid flavor** (`assembleCompleteFdroidDebug`/`Release`).

### Building

```
git clone --recurse-submodules <this repo>
./gradlew assembleCompleteFdroidDebug
```
A GitHub Actions workflow (`.github/workflows/build.yml`) builds the debug APK and uploads it as an artifact. The `libs/setup-wizard` submodule now points to its GitHub mirror, because `gitea.angry.im` is often unreachable.

## Documentation

On how to enable Insular via `adb`, cross-profile file access, God mode (extending app control to apps outside the Work Profile), differences from [Island](https://github.com/oasisfeng/island), etc, see [the documentation](https://secure-system.gitlab.io/Insular/).

## Features

With Insular, you can:
- Isolate your Big Brother apps
- Clone and run multiple accounts simultaneously
- Freeze or archive apps and prevent any background behaviors
- Unfreeze apps on-demand with home screen shortcuts
- Re-freeze marked apps with one tap
- Hide apps
- Selectively enable (or disable) VPN for different group of apps
- Prohibit USB access to mitigate attacks with physical access

If your device is incompatible or not encrypted, you can skip this limitation manually. Please refer to [the XDA post](https://forum.xda-developers.com/android/-t3366295) for details.
To uninstall and remove Insular completely, please first "Destroy Insular" in Settings - Setup - Click the recycle-bin icon besides Insular. If you have already uninstalled Insular app, please "Remove work profile" in your device "Settings - Accounts".

## PERMISSIONS

We only request permissions to achieve what you want. The followings sensitive permissions are requested with reasons:

- **DEVICE-ADMIN**: Device administrator privilege is required to create the Insular space (work profile), which serves as the fundamental functionality of Insular. It will be explicitly requested for your consent.
- **PACKAGE_USAGE_STATS**: Required to correctly recognize the running state of apps. It will be explicitly requested for your consent.
We will never collect data related to your privacy, please read our privacy policy for more details.

## Build Instructions

Island depends on ["deagle" library](https://github.com/oasisfeng/deagle), which must be cloned alongside Island in the same path.

```
\--
  \- island
  \- deagle
```

This project is constructed into several modules, with **assembly** module as the build portal,
to support separate "light" build for core modules, in the form of "product flavor" in Gradle build configuration.

The **"engine"** module shares the same package name with the **"complete"** build, to inherit the profile/device owner privilege.
The **"mobile"** and other modules can be installed and updated separately alongside **"engine"** module for development convenience.

## Open API

Due to the exclusivity nature, user could only use one Android DPC app at a time, and price of switching DPC is far too heavy. To encourage active exploration and broader development in the capabilities of DPC and therefore better benefit users,
Island is devoted to build an open collaboration for community developers, either in development of this project or opening DPC capabilities to 3rd-party apps via open API. Island itself will not focus on the rich set of features, but mainly focuses on building a powerful **engine** as an open platform for much more apps from the community.

Starting from the first public version of Island, all APIs are open to 3rd-party apps with the standard runtime-permission of Android as user authorization. Developers can start building apps now to take advantage of the Island open APIs.

The protocol of all APIs are well defined and maintained in the **[class "Api"](/shared/src/main/java/com/oasisfeng/island/api/Api.java)**. 

## Contribution

If you found bugs, made minor improvements or translated the strings, please feel free to send us pull-requests.

If you are interested in improving the functionality of Island, please create an issue first to discuss your thoughts with us, we are open to collaboration in future development.

If you need new APIs for your apps to take advantage of the DPC capabilities, please feel free to create an issue to describe your app and its use case of those APIs. We are still in the early stage of building a rich set of open APIs.
