/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.morphe.patches.instagram.direct.textdirection

import app.morphe.ExtensionDex
import app.morphe.PatchContexts
import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22t
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A text Compose draws has the direction it settled on, with the text, handed to the extension. */
class ComposeTextDirectionTest {
    @Test
    fun theHookIsInTheExtension() {
        val declared = ExtensionDex.classDef(CHAT_TEXT_DIRECTION).methods
            .filter { AccessFlags.PUBLIC.isSet(it.accessFlags) && AccessFlags.STATIC.isSet(it.accessFlags) }
            .map { "${it.definingClass}->${it.name}(${it.parameterTypes.joinToString("")})${it.returnType}" }
        assertTrue("$COMPOSED is not in the extension: $declared", COMPOSED in declared)
    }

    @Test
    fun theDirectionGoesThroughTheHook() {
        val context = PatchContexts.of(listOf(intrinsics(true), ImmutableClassDef.of(ExtensionDex.classDef(CHAT_TEXT_DIRECTION))))
        val read = context.findDirectionRead()
        assertNotNull(read)
        assertEquals(listOf(2, 1, 3, 0), read!!.let { listOf(it.at, it.direction, it.self, it.spare) })
        val before = code(intrinsics(true))

        context.readComposeTextFromItsFirstLetter()

        val after = context.mutableClassDefBy(TEXT).methods.single().implementation!!.instructions.toList()
        assertEquals("three more", before.size + 3, after.size)
        assertEquals("the text", listOf(Opcode.IGET_OBJECT, 0, 3), listOf(after[3].opcode, (after[3] as TwoRegisterInstruction).registerA, (after[3] as TwoRegisterInstruction).registerB))
        assertEquals("$TEXT->text:Ljava/lang/String;", (after[3] as ReferenceInstruction).reference.toString())
        assertEquals(COMPOSED, (after[4] as ReferenceInstruction).reference.toString())
        assertEquals("the direction and the text", listOf(1, 0), (after[4] as FiveRegisterInstruction).let { listOf(it.registerC, it.registerD) })
        assertEquals("its answer is the direction", listOf(Opcode.MOVE_RESULT, 1), listOf(after[5].opcode, (after[5] as OneRegisterInstruction).registerA))
        assertEquals("Compose's own code after it", before.drop(3).map { it.opcode }, after.drop(6).map { it.opcode })
    }

    /** No such read leaves Compose as it is; a read with no hook in the extension refuses under the patch's name. */
    @Test
    fun withoutAReadNothingChangesAndWithoutTheHookItRefuses() {
        val extension = ImmutableClassDef.of(ExtensionDex.classDef(CHAT_TEXT_DIRECTION))
        val none = PatchContexts.of(listOf(intrinsics(false), extension))
        assertNull(none.findDirectionRead())
        none.readComposeTextFromItsFirstLetter()
        val failure = assertThrows(PatchException::class.java) {
            PatchContexts.of(listOf(intrinsics(true))).readComposeTextFromItsFirstLetter()
        }
        assertTrue(failure.message, failure.message!!.startsWith("Right-to-left text in chats"))
    }

    /**
     * Compose's text constructor as 459 has it, cut down: keeps the text, reads the direction off the style
     * and throws for one it doesn't know. Without [keepsText] the text isn't kept, so there's nothing to hand on.
     */
    private fun intrinsics(keepsText: Boolean): ClassDef {
        val text = ImmutableFieldReference(TEXT, "text", "Ljava/lang/String;")
        val keep = if (keepsText) {
            ImmutableInstruction22c(Opcode.IPUT_OBJECT, 5, 3, text)
        } else {
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 3, text)
        }
        val code = listOf(
            ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 1, 3, 0, 0, 0, 0, ImmutableMethodReference("Ljava/lang/Object;", "<init>", listOf(), "V")),
            keep,
            ImmutableInstruction22c(Opcode.IGET, 1, 4, ImmutableFieldReference(STYLE, "direction", "I")),
            ImmutableInstruction22c(Opcode.IGET_OBJECT, 0, 4, ImmutableFieldReference(STYLE, "locales", "Ljava/util/List;")),
            ImmutableInstruction11n(Opcode.CONST_4, 2, 4),
            // Over itself (2 units), the string (2), the new (2), the constructor (3) and the throw (1).
            ImmutableInstruction22t(Opcode.IF_EQ, 1, 2, 10),
            ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference(UNKNOWN_DIRECTION)),
            ImmutableInstruction21c(Opcode.NEW_INSTANCE, 2, ImmutableTypeReference(THROWN)),
            ImmutableInstruction35c(Opcode.INVOKE_DIRECT, 2, 2, 0, 0, 0, 0, ImmutableMethodReference(THROWN, "<init>", listOf("Ljava/lang/String;"), "V")),
            ImmutableInstruction11x(Opcode.THROW, 2),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        val constructor = ImmutableMethod(
            TEXT, "<init>", listOf(STYLE, "Ljava/lang/String;").map { ImmutableMethodParameter(it, null, null) }, "V",
            AccessFlags.PUBLIC.value or AccessFlags.CONSTRUCTOR.value, null, null, ImmutableMethodImplementation(6, code, null, null),
        )
        val field = ImmutableField(TEXT, "text", "Ljava/lang/String;", AccessFlags.PUBLIC.value or AccessFlags.FINAL.value, null, null, null)
        return ImmutableClassDef(TEXT, AccessFlags.PUBLIC.value, "Ljava/lang/Object;", null, null, null, listOf(field), listOf(constructor))
    }

    private fun code(classDef: ClassDef): List<Instruction> = classDef.methods.single().implementation!!.instructions.toList()

    private companion object {
        const val TEXT = "Lfixture/Intrinsics;"
        const val STYLE = "Lfixture/Style;"
        const val THROWN = "Ljava/lang/IllegalStateException;"
    }
}
