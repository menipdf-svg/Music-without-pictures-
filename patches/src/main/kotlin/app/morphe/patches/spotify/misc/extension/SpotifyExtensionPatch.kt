package app.morphe.patches.spotify.misc.extension

import app.morphe.patcher.patch.bytecodePatch

/**
 * Adds the Spotify extension to the app once, for every patch that uses it.
 */
val spotifyExtensionPatch = bytecodePatch {
    extendWith("extensions/spotify/spotify.mpe")
}
