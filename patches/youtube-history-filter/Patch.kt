import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.InstructionLocation.MatchAfterWithin
import app.morphe.patcher.anyInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.literal
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

// The places that report watched videos were found by Morphe's "Ghost mode" (GPL-3.0,
// https://github.com/MorpheApp/morphe-patches); the fingerprints below follow it.

private const val EXT = "Lrelevance/history/HistoryFilter;"

/** VideoStats2Client.sendPing: every playback and watch time report to YouTube goes through it. */
private object SendPing : Fingerprint(
    returnType = "V",
    filters = listOf(
        anyInstruction(
            string("Final ping for playback "),
            string("Final ping for playback %s has already been sent - Ignoring request"),
        ),
    ),
)

/** Adds the common parameters of the reports. The field read right before "docid" is the video id. */
private object ReportParameters : Fingerprint(
    classFingerprint = SendPing,
    returnType = "V",
    filters = listOf(string("cpn"), string("docid")),
)

/** Sends the same report once more as a log event. */
private object ReportLogEvent : Fingerprint(
    classFingerprint = SendPing,
    returnType = "V",
    filters = listOf(methodCall(name = "createBuilder"), literal(0x1eb)),
)

/** VideoStats3Client.finishWatchTimeSegment: the newer form of the watch time report. */
private object FinishSegment : Fingerprint(
    returnType = "V",
    parameters = listOf("Z", "J"),
    filters = listOf(string("finishWatchTimeSegment called after client was already released.")),
)

private object SegmentIds : Fingerprint(
    classFingerprint = FinishSegment,
    accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = "this", type = "Ljava/lang/String;"),
        methodCall(smali = "Ljava/lang/Object;->getClass()Ljava/lang/Class;", location = MatchAfterImmediately()),
        // the video id
        fieldAccess(opcode = Opcode.IGET_OBJECT, definingClass = "this", type = "Ljava/lang/String;", location = MatchAfterWithin(15)),
        methodCall(smali = "Ljava/lang/Object;->getClass()Ljava/lang/Class;", location = MatchAfterImmediately()),
    ),
)

/** Playback tracking addresses that come with the video. */
private object TrackingPing : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "J"),
    filters = listOf(string("cmt"), string("conn"), string("cpn"), string("remarketing")),
)

private object MainActivityOnCreate : Fingerprint(
    definingClass = "Lcom/google/android/apps/youtube/app/watchwhile/MainActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

private fun <T> List<T>.one(what: String): T = singleOrNull() ?: throw PatchException("Expected one $what, found $size")

private val settingsScreenPatch = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { doc ->
            val app = doc.getElementsByTagName("application").item(0)
            app.appendChild(
                doc.createElement("activity").apply {
                    setAttribute("android:name", "relevance.history.FilterActivity")
                    setAttribute("android:label", "History filter")
                    setAttribute("android:exported", "false")
                    setAttribute("android:theme", "@android:style/Theme.Material.NoActionBar")
                    setAttribute("android:windowSoftInputMode", "adjustResize")
                    setAttribute("android:configChanges", "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden")
                },
            )
        }
    }
}

@Suppress("unused")
val historyFilterPatch = bytecodePatch(
    name = "History filter",
    description = "Asks the decision model Jev, through OpenRouter, whether a video matches what you want to watch, and keeps the others out of your YouTube history. " +
        "Set it up with a long press on the app's icon.",
) {
    compatibleWith(Compatibility(packageName = "com.google.android.youtube", name = "YouTube"))
    dependsOn(settingsScreenPatch)
    extendWith("extension.mpe")

    execute {
        // the setup screen, and the shortcut to it
        MainActivityOnCreate.method.addInstructions(0, "invoke-static/range { p0 .. p0 }, $EXT->onMain(Landroid/app/Activity;)V")

        val parameters = ReportParameters.method.instructions.toList()
        val docid = parameters.indices.filter { ((parameters[it] as? ReferenceInstruction)?.reference as? StringReference)?.string == "docid" }.one("\"docid\"")
        val videoId = (parameters.getOrNull(docid - 1) as? ReferenceInstruction)?.reference as? FieldReference
        if (videoId?.type != "Ljava/lang/String;") throw PatchException("The video id of the reports was not found")

        // v0 is never in use at the start of a method that has locals
        fun MutableMethod.atStart(field: FieldReference, rest: String) {
            if (implementation!!.registerCount - parameterTypes.sumOf { if (it.toString() == "J" || it.toString() == "D") 2.toInt() else 1 } - 1 < 1)
                throw PatchException("$definingClass->$name has no free register")
            addInstructions(0, "move-object/from16 v0, p0\niget-object v0, v0, $field\n$rest")
        }

        // sendPing builds the request and gives it to an executor. The filter takes its place there:
        // it runs the request, holds it until the decision is there, or drops it.
        SendPing.method.apply {
            val code = instructions.toList()
            val at = code.indices.filter {
                val m = (code[it] as? ReferenceInstruction)?.reference as? MethodReference
                m?.name == "execute" && m.parameterTypes.map { p -> p.toString() } == listOf("Ljava/lang/Runnable;")
            }.one("place that sends a report")
            val call = code[at] as FiveRegisterInstruction
            val executor = (code[at] as ReferenceInstruction).reference as MethodReference
            if (!executor.definingClass.startsWith("Ljava/util/concurrent/")) throw PatchException("Reports are sent by ${executor.definingClass}")
            replaceInstruction(at, "invoke-static { v${call.registerC}, v${call.registerD} }, $EXT->send(Ljava/util/concurrent/Executor;Ljava/lang/Runnable;)V")
            atStart(videoId, "invoke-static { v0 }, $EXT->about(Ljava/lang/String;)V")
        }

        // The log event is left out unless the video is kept. It can share its method with the report above, so only the event is skipped.
        ReportLogEvent.method.apply {
            val code = instructions.toList()
            val field = code.indices.filter { (code[it] as? NarrowLiteralInstruction)?.narrowLiteral == 0x1eb }.one("watch time log event")
            val at = (field until code.size).firstOrNull {
                val m = (code[it] as? ReferenceInstruction)?.reference as? MethodReference
                m != null && m.returnType == "Z" && m.parameterTypes.size == 1 && m.parameterTypes[0].startsWith("L")
            } ?: throw PatchException("The watch time log event is not sent where expected")
            if (code[at + 1].opcode.name.startsWith("move-result")) throw PatchException("The result of the watch time log event is used")
            val call = code[at] as FiveRegisterInstruction
            replaceInstruction(at, "nop")
            addInstructions(
                at,
                """
                    invoke-static { }, $EXT->allowEvent()Z
                    move-result t0
                    if-eqz t0, :skip
                    ${code[at].opcode.name} { v${call.registerC}, v${call.registerD} }, ${(code[at] as ReferenceInstruction).reference}
                    :skip
                    nop
                """,
            )
            atStart(videoId, "invoke-static { v0 }, $EXT->about(Ljava/lang/String;)V")
        }

        FinishSegment.method.atStart(
            SegmentIds.instructionMatches[2].instruction.let { (it as ReferenceInstruction).reference as FieldReference },
            """
                invoke-static { v0 }, $EXT->allow(Ljava/lang/String;)Z
                move-result v0
                if-nez v0, :send
                return-void
                :send
                nop
            """,
        )

        TrackingPing.method.apply {
            val code = instructions.toList()
            // the first address that is read; other patches may have added code before it
            val at = code.indices.firstOrNull {
                val m = (code[it] as? ReferenceInstruction)?.reference as? MethodReference
                m?.returnType == "Landroid/net/Uri;" && m.parameterTypes.isEmpty() && code[it + 1].opcode == Opcode.MOVE_RESULT_OBJECT
            } ?: throw PatchException("The tracking address was not found")
            val register = (code[at + 1] as OneRegisterInstruction).registerA
            addInstructions(
                at + 2,
                """
                    invoke-static { v$register }, $EXT->allowTracking(Landroid/net/Uri;)Z
                    move-result t0
                    if-nez t0, :send
                    return-void
                    :send
                    nop
                """,
            )
        }
    }
}
