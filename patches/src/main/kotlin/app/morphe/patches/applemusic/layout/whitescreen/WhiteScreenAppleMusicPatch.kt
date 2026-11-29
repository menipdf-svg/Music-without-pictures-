package app.morphe.patches.applemusic.layout.whitescreen

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patches.applemusic.shared.Constants.COMPATIBILITY_APPLE_MUSIC
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/applemusic/whitescreen/WhiteScreenPatch;"

private const val SURFACE_VIEW = "Landroid/view/SurfaceView;"
private const val TEXTURE_VIEW = "Landroid/view/TextureView;"
private const val GL_SURFACE_VIEW = "Landroid/opengl/GLSurfaceView;"

/**
 * Every view that shows a video frame is one of these framework views, or extends one of them.
 * Every instance, whatever class it is, runs one of these constructors.
 */
private val FRAMEWORK_VIDEO_VIEWS = setOf(SURFACE_VIEW, TEXTURE_VIEW, GL_SURFACE_VIEW)

/**
 * A SurfaceView with either of these set is drawn above the window,
 * where nothing drawn by the app can cover it.
 */
private val SURFACE_Z_ORDER_METHODS = setOf("setZOrderMediaOverlay", "setZOrderOnTop")

private const val BITMAP_FACTORY = "Landroid/graphics/BitmapFactory;"
private val BITMAP_DECODE_METHODS = setOf("decodeStream", "decodeByteArray", "decodeFile", "decodeFileDescriptor")
private const val IMAGE_DECODER = "Landroid/graphics/ImageDecoder;"

private const val IMAGE_VIEW = "Landroid/widget/ImageView;"

/**
 * ImageView methods that show an image loaded from the network, mapped to the parameter type.
 */
private val IMAGE_VIEW_METHODS = mapOf(
    "setImageDrawable" to "Landroid/graphics/drawable/Drawable;",
    "setImageBitmap" to "Landroid/graphics/Bitmap;",
)

/**
 * Code from this repo is not hooked.
 */
private const val MORPHE_PACKAGE_PREFIX = "Lapp/morphe/"

private sealed interface WhiteScreenHook {
    val index: Int
}

/**
 * Right after a video view constructor returns, [register] holds the new view.
 */
private class VideoViewCreatedHook(
    override val index: Int,
    val register: Int,
) : WhiteScreenHook

/**
 * A `BitmapFactory.decode*` call, [register] holds the decoded bitmap right after [index].
 */
private class BitmapDecodeHook(
    override val index: Int,
    val register: Int,
    val isDrawable: Boolean = false,
) : WhiteScreenHook

/**
 * A network call that starts a connection to a host: `InetAddress.getAllByName(String)` (static)
 * or `URL.openConnection()`. The extension fails it for the servers the images come from.
 */
private class NetworkHook(
    override val index: Int,
    val register: Int,
    val isRange: Boolean,
    val isLookup: Boolean,
) : WhiteScreenHook

/**
 * A call to `ImageView.setImageDrawable(Drawable)` or `ImageView.setImageBitmap(Bitmap)`.
 */
private class ImageViewHook(
    override val index: Int,
    val methodName: String,
    val parameterType: String,
    val viewRegister: Int,
    val imageRegister: Int,
    val isRange: Boolean,
) : WhiteScreenHook

/**
 * A call to `SurfaceView.setZOrderMediaOverlay(boolean)` or `SurfaceView.setZOrderOnTop(boolean)`.
 */
private class SurfaceZOrderHook(
    override val index: Int,
    val methodName: String,
    val viewRegister: Int,
    val valueRegister: Int,
    val isRange: Boolean,
) : WhiteScreenHook

@Suppress("unused")
val whiteScreenAppleMusicPatch = bytecodePatch(
    name = "White screen for Apple Music",
    description = "For Apple Music: pictures are not loaded, as if their server cannot be reached. Nothing else changes.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_APPLE_MUSIC)

    extendWith("extensions/applemusic/whitescreen/white-screen.mpe")

    execute {

        // region Videos

        val superclassOf = HashMap<String, String?>()
        classDefForEach { classDef ->
            superclassOf[classDef.type] = classDef.superclass
        }

        val extendsSurfaceViewCache = HashMap<String, Boolean>()
        fun extendsSurfaceView(type: String): Boolean {
            extendsSurfaceViewCache[type]?.let { return it }

            var current: String? = type
            var depth = 0
            var result = false
            while (current != null && depth++ < 50) {
                if (current == SURFACE_VIEW || current == GL_SURFACE_VIEW) {
                    result = true
                    break
                }
                current = superclassOf[current]
            }

            extendsSurfaceViewCache[type] = result
            return result
        }

        val extendsImageViewCache = HashMap<String, Boolean>()
        fun extendsImageView(type: String): Boolean {
            extendsImageViewCache[type]?.let { return it }

            var current: String? = type
            var depth = 0
            var result = false
            while (current != null && depth++ < 50) {
                if (current == IMAGE_VIEW) {
                    result = true
                    break
                }
                current = superclassOf[current]
            }

            extendsImageViewCache[type] = result
            return result
        }

        fun findHooks(instructions: Iterable<Instruction>): List<WhiteScreenHook> {
            val hooks = mutableListOf<WhiteScreenHook>()

            val list = instructions.toList()
            list.forEachIndexed { index, instruction ->
                val reference = (instruction as? ReferenceInstruction)?.reference as? MethodReference
                    ?: return@forEachIndexed

                when (instruction.opcode) {
                    Opcode.INVOKE_STATIC, Opcode.INVOKE_STATIC_RANGE -> {
                        if (reference.definingClass == "Ljava/net/InetAddress;" &&
                            reference.name == "getAllByName" &&
                            reference.parameterTypes.size == 1
                        ) {
                            when (instruction) {
                                is FiveRegisterInstruction -> if (instruction.registerCount == 1) {
                                    hooks += NetworkHook(index, instruction.registerC, false, true)
                                }

                                is RegisterRangeInstruction -> if (instruction.registerCount == 1) {
                                    hooks += NetworkHook(index, instruction.startRegister, true, true)
                                }

                                else -> {}
                            }
                            return@forEachIndexed
                        }

                        val isBitmapFactory = reference.definingClass == BITMAP_FACTORY &&
                                reference.name in BITMAP_DECODE_METHODS
                        val isImageDecoderBitmap = reference.definingClass == IMAGE_DECODER &&
                                reference.name == "decodeBitmap"
                        val isImageDecoderDrawable = reference.definingClass == IMAGE_DECODER &&
                                reference.name == "decodeDrawable"
                        if (!isBitmapFactory && !isImageDecoderBitmap && !isImageDecoderDrawable) {
                            return@forEachIndexed
                        }

                        val next = list.getOrNull(index + 1) ?: return@forEachIndexed
                        if (next.opcode != Opcode.MOVE_RESULT_OBJECT) return@forEachIndexed
                        hooks += BitmapDecodeHook(
                            index + 1,
                            (next as OneRegisterInstruction).registerA,
                            isImageDecoderDrawable,
                        )
                    }

                    Opcode.INVOKE_DIRECT, Opcode.INVOKE_DIRECT_RANGE -> {
                        if (reference.name != "<init>" || reference.definingClass !in FRAMEWORK_VIDEO_VIEWS) {
                            return@forEachIndexed
                        }

                        val viewRegister = when (instruction) {
                            is FiveRegisterInstruction -> instruction.registerC
                            is RegisterRangeInstruction -> instruction.startRegister
                            else -> return@forEachIndexed
                        }

                        hooks += VideoViewCreatedHook(index, viewRegister)
                    }

                    Opcode.INVOKE_VIRTUAL, Opcode.INVOKE_VIRTUAL_RANGE -> {
                        if (reference.definingClass == "Ljava/net/URL;" &&
                            reference.name == "openConnection" &&
                            reference.parameterTypes.isEmpty()
                        ) {
                            when (instruction) {
                                is FiveRegisterInstruction -> if (instruction.registerCount == 1) {
                                    hooks += NetworkHook(index, instruction.registerC, false, false)
                                }

                                is RegisterRangeInstruction -> if (instruction.registerCount == 1) {
                                    hooks += NetworkHook(index, instruction.startRegister, true, false)
                                }

                                else -> {}
                            }
                            return@forEachIndexed
                        }

                        val imageParameterType = IMAGE_VIEW_METHODS[reference.name]
                        if (imageParameterType != null) {
                            if (reference.returnType == "V" &&
                                reference.parameterTypes.size == 1 &&
                                reference.parameterTypes[0].toString() == imageParameterType &&
                                extendsImageView(reference.definingClass)
                            ) {
                                when (instruction) {
                                    is FiveRegisterInstruction -> {
                                        // Only registers 0-15 fit the non-range invoke-static.
                                        if (instruction.registerCount == 2 &&
                                            instruction.registerC < 16 && instruction.registerD < 16
                                        ) {
                                            hooks += ImageViewHook(
                                                index, reference.name, imageParameterType,
                                                instruction.registerC, instruction.registerD, false,
                                            )
                                        }
                                    }

                                    is RegisterRangeInstruction -> {
                                        if (instruction.registerCount == 2) {
                                            hooks += ImageViewHook(
                                                index, reference.name, imageParameterType,
                                                instruction.startRegister, instruction.startRegister + 1, true,
                                            )
                                        }
                                    }

                                    else -> {}
                                }
                            }
                            return@forEachIndexed
                        }

                        if (reference.name !in SURFACE_Z_ORDER_METHODS ||
                            reference.returnType != "V" ||
                            reference.parameterTypes.size != 1 ||
                            reference.parameterTypes[0].toString() != "Z" ||
                            !extendsSurfaceView(reference.definingClass)
                        ) {
                            return@forEachIndexed
                        }

                        when (instruction) {
                            is FiveRegisterInstruction -> {
                                if (instruction.registerCount != 2) return@forEachIndexed
                                hooks += SurfaceZOrderHook(
                                    index,
                                    reference.name,
                                    instruction.registerC,
                                    instruction.registerD,
                                    isRange = false,
                                )
                            }

                            is RegisterRangeInstruction -> {
                                if (instruction.registerCount != 2) return@forEachIndexed
                                hooks += SurfaceZOrderHook(
                                    index,
                                    reference.name,
                                    instruction.startRegister,
                                    instruction.startRegister + 1,
                                    isRange = true,
                                )
                            }

                            else -> {}
                        }
                    }

                    else -> {}
                }
            }

            // Pictures are blocked at the network and when they are decoded. Videos and icons stay untouched.
            return hooks.filter { it is NetworkHook || it is BitmapDecodeHook }
        }

        // Find the classes first, and change them after the iteration is done.
        val classesToPatch = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith(MORPHE_PACKAGE_PREFIX)) return@classDefForEach

            val hasHooks = classDef.methods.any { method ->
                val instructions = method.implementation?.instructions ?: return@any false
                findHooks(instructions).isNotEmpty()
            }
            if (hasHooks) classesToPatch += classDef.type
        }

        var videoViewHookCount = 0
        var zOrderHookCount = 0
        var imageViewHookCount = 0
        var bitmapHookCount = 0
        var networkHookCount = 0

        classesToPatch.forEach { classType ->
            mutableClassDefBy(classType).methods.forEach { method ->
                val instructions = method.implementation?.instructions ?: return@forEach

                // From the last index to the first, so the indices of the hooks still to apply don't move.
                findHooks(instructions).sortedByDescending { it.index }.forEach { hook ->
                    when (hook) {
                        is VideoViewCreatedHook -> {
                            val register = "v${hook.register}"
                            method.addInstruction(
                                hook.index + 1,
                                "invoke-static/range { $register .. $register }, " +
                                        "$EXTENSION_CLASS->onVideoViewCreated(Landroid/view/View;)V",
                            )
                            videoViewHookCount++
                        }

                        is NetworkHook -> {
                            val register = "v${hook.register}"
                            val target = if (hook.isLookup) {
                                "$EXTENSION_CLASS->getAllByName(Ljava/lang/String;)[Ljava/net/InetAddress;"
                            } else {
                                "$EXTENSION_CLASS->openConnection(Ljava/net/URL;)Ljava/net/URLConnection;"
                            }
                            method.replaceInstruction(
                                hook.index,
                                if (hook.isRange) {
                                    "invoke-static/range { $register .. $register }, $target"
                                } else {
                                    "invoke-static { $register }, $target"
                                },
                            )
                            networkHookCount++
                        }

                        is BitmapDecodeHook -> {
                            val register = "v${hook.register}"
                            val replaceMethod = if (hook.isDrawable) {
                                "replaceDrawable(Landroid/graphics/drawable/Drawable;)Landroid/graphics/drawable/Drawable;"
                            } else {
                                "replaceBitmap(Landroid/graphics/Bitmap;)Landroid/graphics/Bitmap;"
                            }
                            method.addInstructions(
                                hook.index + 1,
                                """
                                    invoke-static/range { $register .. $register }, $EXTENSION_CLASS->$replaceMethod
                                    move-result-object $register
                                """,
                            )
                            bitmapHookCount++
                        }

                        is ImageViewHook -> {
                            val view = "v${hook.viewRegister}"
                            val image = "v${hook.imageRegister}"
                            val target = "$EXTENSION_CLASS->${hook.methodName}(Landroid/widget/ImageView;${hook.parameterType})V"
                            method.replaceInstruction(
                                hook.index,
                                if (hook.isRange) {
                                    "invoke-static/range { $view .. $image }, $target"
                                } else {
                                    "invoke-static { $view, $image }, $target"
                                },
                            )
                            imageViewHookCount++
                        }

                        is SurfaceZOrderHook -> {
                            val view = "v${hook.viewRegister}"
                            val value = "v${hook.valueRegister}"
                            val target = "$EXTENSION_CLASS->${hook.methodName}(Landroid/view/SurfaceView;Z)V"
                            method.replaceInstruction(
                                hook.index,
                                if (hook.isRange) {
                                    "invoke-static/range { $view .. $value }, $target"
                                } else {
                                    "invoke-static { $view, $value }, $target"
                                },
                            )
                            zOrderHookCount++
                        }
                    }
                }
            }
        }

        if (videoViewHookCount == 0) {
            Logger.getLogger(this::class.java.name).warning(
                "White screen: no video view (SurfaceView or TextureView) was found"
            )
        }

        Logger.getLogger(this::class.java.name).info(
            "White screen: hooked $videoViewHookCount video view constructor calls " +
                    "and $zOrderHookCount SurfaceView z-order calls and $imageViewHookCount ImageView calls and $bitmapHookCount bitmap decodes and $networkHookCount network calls in ${classesToPatch.size} classes"
        )

        // endregion
    }
}
