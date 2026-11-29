package app.morphe.patches.spotify.layout.artists

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.spotify.misc.extension.spotifyExtensionPatch
import app.morphe.patches.spotify.shared.Constants.COMPATIBILITY_SPOTIFY
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private const val EXTENSION_CLASS = "Lapp/morphe/extension/spotify/patches/BlockArtistsPatch;"
private const val EXTENSION_PACKAGE_PREFIX = "Lapp/morphe/extension/"
private const val MEDIA_SESSION = "Landroid/media/session/MediaSession;"
private const val MEDIA_METADATA = "Landroid/media/MediaMetadata;"
private const val EXTENSION_HOOK = "$EXTENSION_CLASS->setMetadata($MEDIA_SESSION$MEDIA_METADATA)V"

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
val blockArtistsPatch = bytecodePatch(
    name = "Block artists",
    description = "Skips songs by artists you block, or by every artist that is not on your allowed list.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    dependsOn(spotifyExtensionPatch)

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

        // Spotify reports the playing song (title and artist) to the system through this call.
        val classesToPatch = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(EXTENSION_PACKAGE_PREFIX)) return@classDefForEach

            val hasHook = classDef.methods.any { method ->
                method.implementation?.instructions?.any { it.isSetMetadata() } == true
            }
            if (hasHook) classesToPatch += classDef.type
        }

        var hookCount = 0
        classesToPatch.forEach { classType ->
            mutableClassDefBy(classType).methods.forEach { method ->
                val instructions = method.implementation?.instructions ?: return@forEach

                instructions.mapIndexedNotNull { index, instruction ->
                    if (!instruction.isSetMetadata()) return@mapIndexedNotNull null
                    when (instruction) {
                        is FiveRegisterInstruction ->
                            index to "invoke-static { v${instruction.registerC}, v${instruction.registerD} }, $EXTENSION_HOOK"

                        is RegisterRangeInstruction ->
                            index to "invoke-static/range { v${instruction.startRegister} .. v${instruction.startRegister + 1} }, $EXTENSION_HOOK"

                        else -> null
                    }
                }.forEach { (index, replacement) ->
                    method.replaceInstruction(index, replacement)
                    hookCount++
                }
            }
        }

        if (hookCount == 0) {
            throw PatchException("Block artists: the call that reports the playing song was not found")
        }

        logger.info("Block artists: hooked $hookCount calls in ${classesToPatch.size} classes")
    }
}

private fun com.android.tools.smali.dexlib2.iface.instruction.Instruction.isSetMetadata(): Boolean {
    if (opcode != Opcode.INVOKE_VIRTUAL && opcode != Opcode.INVOKE_VIRTUAL_RANGE) return false
    val reference = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    if (reference.definingClass != MEDIA_SESSION || reference.name != "setMetadata") return false
    if (reference.parameterTypes.size != 1 || reference.parameterTypes[0].toString() != MEDIA_METADATA) return false

    return when (this) {
        is FiveRegisterInstruction -> registerCount == 2 && registerC < 16 && registerD < 16
        is RegisterRangeInstruction -> registerCount == 2
        else -> false
    }
}
