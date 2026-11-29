package app.morphe.patches.applemusic.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

internal object Constants {
    val COMPATIBILITY_APPLE_MUSIC = Compatibility(
        name = "Apple Music",
        packageName = "com.apple.android.music",
        apkFileType = ApkFileType.APKM,
        appIconColor = 0xFA2D48,
        signatures = setOf(
            "88ba590ec2e1ea33c4458daf59489faee2cef297a9b4071e18cf82ef531100aa"
        ),
        targets = listOf(
            AppTarget(
                version = "7.0.3",
                minSdk = 30,
                isExperimental = true
            ),
            AppTarget(
                version = "7.0.2",
                minSdk = 30,
                isExperimental = true
            )
        )
    )
}
