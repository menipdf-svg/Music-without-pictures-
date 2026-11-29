package app.morphe.patches.music.layout.artists

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.musicVideoIdHook
import app.morphe.patches.music.video.information.musicVideoInformationPatch
import app.morphe.patches.music.video.playerresponse.Hook
import app.morphe.patches.music.video.playerresponse.addPlayerResponseMethodHook
import app.morphe.patches.music.video.playerresponse.musicPlayerResponseMethodHookPatch
import java.util.logging.Logger

private const val EXTENSION_CLASS = "Lapp/morphe/extension/music/patches/BlockArtistsPatch;"

/**
 * A string as a smali literal. Everything outside plain ASCII is escaped.
 */
private fun String.toSmaliLiteral(): String = buildString {
    append('"')
    for (c in this@toSmaliLiteral) {
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c.code in 32..126 -> append(c)
            else -> append("\\u%04x".format(c.code))
        }
    }
    append('"')
}

@Suppress("unused")
val blockArtistsMusicPatch = bytecodePatch(
    name = "Block artists",
    description = "Skips songs by artists you block, or by every artist that is not on your allowed list.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    dependsOn(
        sharedExtensionPatch,
        musicVideoInformationPatch,
        musicPlayerResponseMethodHookPatch,
    )

    val blockedArtists by stringOption(
        key = "blockedArtists",
        title = "Blocked artists",
        description = "Artist names to skip, separated by commas or new lines. " +
            "A song is skipped when one of its artists is on this list.",
    )

    val allowedArtists by stringOption(
        key = "allowedArtists",
        title = "Allowed artists",
        description = "Artist names that may play, separated by commas or new lines. " +
            "When this is not empty, every song by an artist that is not on this list is skipped.",
    )

    execute {
        val logger = Logger.getLogger("BlockArtistsPatch")

        val blocked = blockedArtists?.trim().orEmpty()
        val allowed = allowedArtists?.trim().orEmpty()

        if (blocked.isEmpty() && allowed.isEmpty()) {
            logger.info("Block artists: both lists are empty, nothing is blocked")
            return@execute
        }

        // The lists are written into the extension.
        val extensionClass = mutableClassDefBy(EXTENSION_CLASS)
        fun setList(methodName: String, value: String) {
            val method = extensionClass.methods.firstOrNull { it.name == methodName }
                ?: throw PatchException("Block artists: $methodName was not found in the extension")
            method.addInstructions(
                0,
                """
                    const-string v0, ${value.toSmaliLiteral()}
                    return-object v0
                """,
            )
        }
        setList("getBlockedArtists", blocked)
        setList("getAllowedArtists", allowed)

        // Early, before a song is loaded: find out who the artist is, so the answer is ready
        // when the song becomes the current one.
        addPlayerResponseMethodHook(
            Hook.VideoId("$EXTENSION_CLASS->prefetch(Ljava/lang/String;)V")
        )

        // When the current song changes: skip it if the artist is not allowed.
        musicVideoIdHook("$EXTENSION_CLASS->onVideoChanged(Ljava/lang/String;)V")
    }
}
