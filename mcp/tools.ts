// Pinned downloads: exact version + checksum, so an agent never runs a tool that changed underneath it.
export interface Tool {
  file: string;
  url: string;
  sha256: string;
}
const maven = 'https://repo1.maven.org/maven2/org/jetbrains';
export const TOOLS: Record<string, Tool> = {
  revanced: { file: 'revanced-cli-6.0.0-all.jar', url: 'https://github.com/ReVanced/revanced-cli/releases/download/v6.0.0/revanced-cli-6.0.0-all.jar', sha256: 'c25549bc17d59d2eb94fa5f86e60e9b77a02772ca88f7050f8f1276f923a9958' },
  morphe: { file: 'morphe-desktop-2.8.0-all.jar', url: 'https://github.com/MorpheApp/morphe-cli/releases/download/v2.8.0/morphe-desktop-2.8.0-all.jar', sha256: '75553a93e8fe8e12032a0e0ce1129191a8acd6e8198362e43dc2611214e5ead0' },
  jadx: { file: 'jadx-1.5.7.zip', url: 'https://github.com/skylot/jadx/releases/download/v1.5.7/jadx-1.5.7.zip', sha256: '1755e4242ade71a077438723689f404079592ec7764a3a0572f98fef94ebcbf3' },
  apktool: { file: 'apktool_3.0.3.jar', url: 'https://github.com/iBotPeaches/Apktool/releases/download/v3.0.3/apktool_3.0.3.jar', sha256: 'dbf930b076c6b9be08d57c449cacefc3bdd6b71ebd59b3066fc0e1f5b14f9423' },
  apkeditor: { file: 'APKEditor-1.4.9.jar', url: 'https://github.com/REAndroid/APKEditor/releases/download/V1.4.9/APKEditor-1.4.9.jar', sha256: 'a9cd40df818845456be6d696de6110c89edf4b0a0580cb83438ed6b25a366e67' },
  // for patches that bring Java classes along (patch/extension)
  r8: { file: 'r8-9.6.3.jar', url: 'https://dl.google.com/dl/android/maven2/com/android/tools/r8/9.6.3/r8-9.6.3.jar', sha256: '1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac' },
  android: { file: 'android-all-14.jar', url: 'https://repo1.maven.org/maven2/org/robolectric/android-all/14-robolectric-10818077/android-all-14-robolectric-10818077.jar', sha256: '6be2218c6a53fe3c57bc22ebdc723edcb7270a8a6f187545708aa5c0ed813977' },
};
export const KOTLIN: Tool[] = [
  { file: 'kotlin-compiler-embeddable-2.5.0.jar', url: `${maven}/kotlin/kotlin-compiler-embeddable/2.5.0/kotlin-compiler-embeddable-2.5.0.jar`, sha256: '16f389272d6bfd2a02dde9b2f5b99048de8a55ffa03877accb45ec46fba15b81' },
  { file: 'kotlin-stdlib-2.5.0.jar', url: `${maven}/kotlin/kotlin-stdlib/2.5.0/kotlin-stdlib-2.5.0.jar`, sha256: '6163cdd7e635d01bf9f0329f9b4e7f67bb46454497c235e82d129fee470183a7' },
  { file: 'kotlin-script-runtime-2.5.0.jar', url: `${maven}/kotlin/kotlin-script-runtime/2.5.0/kotlin-script-runtime-2.5.0.jar`, sha256: 'a990932c6a7e24c06da8138f1641366f3ccf6b767c79a703c893e4d198789e21' },
  { file: 'kotlin-reflect-1.6.10.jar', url: `${maven}/kotlin/kotlin-reflect/1.6.10/kotlin-reflect-1.6.10.jar`, sha256: '3277ac102ae17aad10a55abec75ff5696c8d109790396434b496e75087854203' },
  { file: 'kotlin-daemon-embeddable-2.5.0.jar', url: `${maven}/kotlin/kotlin-daemon-embeddable/2.5.0/kotlin-daemon-embeddable-2.5.0.jar`, sha256: '68e7b6065b9270e64143b73156898182f9c167c4922ad921d5c1791872a52f8d' },
  { file: 'annotations-13.0.jar', url: `${maven}/annotations/13.0/annotations-13.0.jar`, sha256: 'ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478' },
  { file: 'kotlinx-coroutines-core-jvm-1.8.0.jar', url: `${maven}/kotlinx/kotlinx-coroutines-core-jvm/1.8.0/kotlinx-coroutines-core-jvm-1.8.0.jar`, sha256: '9860906a1937490bf5f3b06d2f0e10ef451e65b95b269f22daf68a3d1f5065c5' },
];
