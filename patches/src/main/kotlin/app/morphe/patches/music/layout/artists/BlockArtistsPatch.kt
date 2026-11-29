package app.morphe.patches.music.layout.artists

import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.settings.PreferenceScreen
import app.morphe.patches.music.misc.settings.settingsPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.musicVideoIdHook
import app.morphe.patches.music.video.information.musicVideoInformationPatch
import app.morphe.patches.music.video.playerresponse.Hook
import app.morphe.patches.music.video.playerresponse.addPlayerResponseMethodHook
import app.morphe.patches.music.video.playerresponse.musicPlayerResponseMethodHookPatch
import app.morphe.patches.shared.misc.settings.preference.InputType
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference
import app.morphe.patches.shared.misc.settings.preference.PreferenceScreenPreference.Sorting
import app.morphe.patches.shared.misc.settings.preference.SwitchPreference
import app.morphe.patches.shared.misc.settings.preference.TextPreference

private const val EXTENSION_CLASS = "Lapp/morphe/extension/music/patches/BlockArtistsPatch;"

@Suppress("unused")
val blockArtistsMusicPatch = bytecodePatch(
    name = "Block artists",
    description = "Adds a settings screen in YouTube Music where you block artists, " +
        "or allow only the artists you choose. Songs by other artists are skipped.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    dependsOn(
        sharedExtensionPatch,
        settingsPatch,
        musicVideoInformationPatch,
        musicPlayerResponseMethodHookPatch,
    )

    execute {
        // The lists are edited inside the YouTube Music settings.
        PreferenceScreen.GENERAL.addPreferences(
            PreferenceScreenPreference(
                key = "morphe_music_block_artists_screen",
                sorting = Sorting.UNSORTED,
                preferences = setOf(
                    SwitchPreference("morphe_music_block_artists_enabled"),
                    TextPreference(
                        key = "morphe_music_blocked_artists",
                        inputType = InputType.TEXT_MULTI_LINE
                    ),
                    TextPreference(
                        key = "morphe_music_allowed_artists",
                        inputType = InputType.TEXT_MULTI_LINE
                    )
                )
            )
        )

        // Early, before a song is loaded: find out who the artist is.
        addPlayerResponseMethodHook(
            Hook.VideoId("$EXTENSION_CLASS->prefetch(Ljava/lang/String;)V")
        )

        // When the current song changes: skip it if the artist is not allowed.
        musicVideoIdHook("$EXTENSION_CLASS->onVideoChanged(Ljava/lang/String;)V")
    }
}
