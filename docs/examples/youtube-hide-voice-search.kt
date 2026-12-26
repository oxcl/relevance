import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

@Suppress("unused")
val patch = bytecodePatch(
    name = "Hide voice search button",
    description = "Removes the microphone button next to the search box.",
) {
    compatibleWith(Compatibility(packageName = "com.google.android.youtube", name = "YouTube"))

    execute {
        // The search screen's onCreateView. The button starts hidden and is only shown if "voice search is available".
        val method = Fingerprint(
            returnType = "Landroid/view/View;",
            strings = listOf("voz-target-id", "search-lens-button"),
        ).method
        val code = method.instructions.toList()

        // available = check(); this.available = available; if (micButton != null && available) micButton.setOnClickListener(…)
        val hits = (1 until code.size - 3).filter { i ->
            val button = (code[i + 1] as? ReferenceInstruction)?.reference as? FieldReference
            code[i - 1].opcode == Opcode.MOVE_RESULT &&
                code[i].opcode == Opcode.IPUT_BOOLEAN &&
                code[i + 1].opcode == Opcode.IGET_OBJECT && button?.type == "Landroid/view/View;" &&
                code[i + 2].opcode == Opcode.IF_EQZ &&
                code[i + 3].opcode == Opcode.IF_EQZ &&
                (code[i + 3] as OneRegisterInstruction).registerA == (code[i] as TwoRegisterInstruction).registerA
        }
        val at = hits.singleOrNull() ?: throw PatchException("Expected one voice search check, found ${hits.size}")
        val register = (code[at] as TwoRegisterInstruction).registerA
        method.addInstruction(at, "const/4 v$register, 0x0")
    }
}
