/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.textdirection

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patches.instagram.misc.extension.classesLoadingString
import app.morphe.patches.instagram.misc.extension.jumpTargets
import app.morphe.patches.instagram.misc.extension.loadsString
import app.morphe.patches.instagram.misc.extension.patchLog
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val PATCH = "Right-to-left text in chats"

internal const val CHAT_TEXT_DIRECTION = "Lapp/hushgram/extension/instagram/direct/ChatTextDirection;"

/** The extension's hook on the direction Compose settled on for a text. */
internal const val COMPOSED = "$CHAT_TEXT_DIRECTION->composed(ILjava/lang/String;)I"

/** What Compose throws for a direction it doesn't know, in the constructor that picks how a text is laid out. */
internal const val UNKNOWN_DIRECTION = "Invalid TextDirection."

/**
 * Where Compose's text constructor reads the direction it settled on: the index of the read, the
 * direction's register, the register holding `this`, the field `this` keeps the text in, and a register
 * the next instruction writes, so it's free until then.
 */
internal class DirectionRead(
    val method: Method, val at: Int, val direction: Int, val self: Int, val text: FieldReference, val spare: Int,
)

/**
 * The one place Compose reads a text's settled direction before it picks how to lay the text out
 * (AndroidParagraphIntrinsics' constructor, 08hW on 459's 386513489). Null, with a warning, when it isn't
 * exactly one. Refuses without the extension's hook.
 */
internal fun BytecodePatchContext.findDirectionRead(): DirectionRead? {
    val reads = classesLoadingString(UNKNOWN_DIRECTION).flatMap { it.methods }
        .filter { it.name == "<init>" && loadsString(it, UNKNOWN_DIRECTION) }
        .mapNotNull(::directionRead)
    val read = reads.singleOrNull()
    if (read == null) {
        patchLog.warning(
            "$PATCH: found ${reads.size} places Compose reads a text's direction, so messages on Instagram's newer " +
                "chat screen keep Instagram's direction",
        )
        return null
    }
    if (classDefByOrNull(CHAT_TEXT_DIRECTION)?.methods?.any {
            "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" == COMPOSED &&
                AccessFlags.STATIC.isSet(it.accessFlags) && AccessFlags.PUBLIC.isSet(it.accessFlags)
        } != true
    ) {
        throw PatchException("$PATCH: the extension has no public static $COMPOSED")
    }
    return read
}

/** Hands the direction Compose settled on, with the text, to the extension, and uses its answer. */
internal fun BytecodePatchContext.readComposeTextFromItsFirstLetter() {
    val read = findDirectionRead() ?: return
    val method = mutableClassDefBy(read.method.definingClass).methods.single {
        it.name == read.method.name && it.parameterTypes.map(Any::toString) == read.method.parameterTypes.map(Any::toString)
    }
    method.addInstructions(
        read.at + 1,
        """
            iget-object v${read.spare}, v${read.self}, ${read.text.definingClass}->${read.text.name}:Ljava/lang/String;
            invoke-static { v${read.direction}, v${read.spare} }, $COMPOSED
            move-result v${read.direction}
        """,
    )
}

/**
 * [method]'s read of the direction: the last int read from a field into the register its first check
 * compares, before the string it throws, after it has kept the text in a String field of its own. Null
 * when any of that isn't there, a register is above v15, or something jumps in right after the read.
 */
private fun directionRead(method: Method): DirectionRead? {
    val code = method.implementation?.instructions?.toList() ?: return null
    val thrown = code.indexOfFirst {
        (it.opcode == Opcode.CONST_STRING || it.opcode == Opcode.CONST_STRING_JUMBO) &&
            ((it as ReferenceInstruction).reference as StringReference).string == UNKNOWN_DIRECTION
    }
    if (thrown < 0) return null
    val check = (thrown - 1 downTo 0).firstOrNull { code[it].opcode == Opcode.IF_EQ } ?: return null
    val compared = (code[check] as TwoRegisterInstruction).let { listOf(it.registerA, it.registerB) }
    val at = (check - 1 downTo 0).firstOrNull {
        code[it].opcode == Opcode.IGET && (code[it] as OneRegisterInstruction).registerA in compared &&
            ((code[it] as ReferenceInstruction).reference as FieldReference).type == "I"
    } ?: return null
    val direction = (code[at] as OneRegisterInstruction).registerA
    val kept = (0 until at).mapNotNull { index ->
        val field = (code[index] as? ReferenceInstruction)?.reference as? FieldReference
        field?.takeIf {
            code[index].opcode == Opcode.IPUT_OBJECT && it.type == "Ljava/lang/String;" && it.definingClass == method.definingClass
        }?.let { index to it }
    }.singleOrNull() ?: return null
    val self = (code[kept.first] as TwoRegisterInstruction).registerB
    // Nothing between keeping the text and the read may put something else where `this` is.
    if ((kept.first + 1..at).any { code[it].opcode.setsRegister() && (code[it] as? OneRegisterInstruction)?.registerA == self }) return null
    val next = code.getOrNull(at + 1)?.takeIf { it.opcode == Opcode.IGET_OBJECT } as? TwoRegisterInstruction ?: return null
    val spare = next.registerA
    if (spare == next.registerB || spare == direction || spare == self) return null
    if (maxOf(direction, self, spare) > 15 || at + 1 in method.jumpTargets()) return null
    return DirectionRead(method, at, direction, self, kept.second, spare)
}
