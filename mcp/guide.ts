export type PatchTool = 'revanced' | 'morphe';

const pick = (t: PatchTool) =>
  t === 'revanced'
    ? { ns: 'app.revanced.patcher', run: 'apply', any: (p: string) => JSON.stringify(p), pin: (p: string, v: string) => `compatibleWith("${p}"("${v}"))`, find: (c: string, m: string) => `firstMethod { definingClass == "${c}" && name == "${m}" }` }
    : { ns: 'app.morphe.patcher', run: 'execute', any: (p: string) => `Compatibility(packageName = ${JSON.stringify(p)}, name = ${JSON.stringify(p)})`, pin: (p: string, v: string) => `compatibleWith(Compatibility(packageName = "${p}", name = "${p}", targets = listOf(AppTarget("${v}"))))`, find: (c: string, m: string) => `mutableClassDefBy("${c}").methods.first { it.name == "${m}" }` };

export function scaffold(t: PatchTool, name: string, description: string, pkg: string, version: string) {
  const k = pick(t);
  return `import ${k.ns}.extensions.InstructionExtensions.addInstructions
${t === 'revanced' ? `import ${k.ns}.firstMethod\n` : ''}import ${k.ns}.patch.PatchException
${t === 'morphe' ? `import ${k.ns}.patch.AppTarget\nimport ${k.ns}.patch.Compatibility\n` : ''}import ${k.ns}.patch.bytecodePatch

// Patches must be public top-level values. The name is what Relevance shows to the user.
@Suppress("unused")
val patch = bytecodePatch(
    name = ${JSON.stringify(name)},
    description = ${JSON.stringify(description)},
) {
    // Any version. If the patch relies on obfuscated names, limit it to the version it was written for:
    // ${k.pin(pkg, version)}
    compatibleWith(${k.any(pkg)})

    ${k.run} {
        // TODO: point this at the method to change (names as in the smali/ folder)
        val method = ${k.find(`L${pkg.replace(/\./g, '/')}/Example;`, 'isEnabled')}

        // Example: always return true.
        method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
    }
}
`;
}

export const guide = (t: PatchTool) => {
  const k = pick(t);
  return `Writing a ${t === 'revanced' ? 'ReVanced' : 'Morphe'} patch

1. Understand the app in java/ (readable, approximate), then confirm in smali/ (exact names, registers, instructions).
2. Edit Patch.kt. It is compiled against ${k.ns}.* and com.android.tools.smali.dexlib2.*.
3. Call build_patch. It compiles, applies the patch to the original APK, and reports errors. Repeat until it applies.
4. Call inspect_build to see exactly what changed. With a device, use the device tool and check the behaviour, not only that the app starts.
5. Call publish_patch only once the user has agreed.

Finding a method (in ${k.run} { }):
  ${k.find('Lcom/example/Foo;', 'bar')}
${
  t === 'revanced'
    ? `  firstMethod("a string constant used in the method") { returnType == "Z" }`
    : `  Fingerprint(returnType = "Z", strings = listOf("a string constant used in the method")).method   // import ${k.ns}.Fingerprint`
}
Obfuscated names change with every release: for minified code, match on string constants, types and access flags.
Relevance rebuilds when the app updates. A patch that no longer matches must fail (throw PatchException), never change the wrong method.

Finding the spot inside a method: never use a fixed index. Match what surrounds it, and require exactly one hit:
  val code = method.instructions.toList()
  val at = code.indices.filter { i ->
      code[i].opcode == Opcode.INVOKE_VIRTUAL &&
          ((code[i] as ReferenceInstruction).reference as? MethodReference)?.name == "setVisibility"
  }.singleOrNull() ?: throw PatchException("The place to change was not found")
  // Opcode: com.android.tools.smali.dexlib2; ReferenceInstruction, OneRegisterInstruction (registerA), TwoRegisterInstruction:
  // com.android.tools.smali.dexlib2.iface.instruction; MethodReference, FieldReference: com.android.tools.smali.dexlib2.iface.reference
Resource ids (0x7f…) also change with every release. Don't hard-code them.
To check that a patch survives updates, open_app another version of the app: Patch.kt is kept, so build_patch tries it there.

Changing it (import ${k.ns}.extensions.InstructionExtensions.*):
  addInstructions(index, smali)   replaceInstruction(index, smali)   removeInstruction(index)   instructions
Registers: p0 is "this" in instance methods; parameters are p1…; v0… are locals and only exist if the method's .locals allows it.
A method whose .locals is 0 has no v0: overwrite a parameter register instead.

Resources: resourcePatch { ${k.run} { document("res/values/strings.xml").use { doc -> … } } }   // import ${k.ns}.patch.resourcePatch
${
  t === 'morphe'
    ? `Java code: for anything longer than a few instructions (network, settings, screens), put plain Java 8 classes in patch/extension/**/*.java, against Android's own classes only.
  They are compiled into the bundle; add extendWith("extension.mpe") to the bytecodePatch, and call them with invoke-static {v0}, Lyour/pkg/Your;->method(Ljava/lang/String;)V
  In smali passed to addInstructions, t0, t1… are free registers the patcher picks. Example: patches/youtube-history-filter in the Relevance repository.
`
    : ''
}Several patches may live in Patch.kt; dependsOn(other) links them.`;
};
