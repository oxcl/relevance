{
  description = "relevance dev environment";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs = { nixpkgs, flake-utils, ... }:
    flake-utils.lib.eachDefaultSystem (system:
      let
        pkgs = import nixpkgs { inherit system; config.allowUnfree = true; config.android_sdk.accept_license = true; };
        # Android emulator with Google Play. A separate shell, because it downloads several GB.
        android = pkgs.androidenv.composeAndroidPackages {
          platformVersions = [ "34" ];
          buildToolsVersions = [ "36.0.0" ];
          includeEmulator = true;
          includeSystemImages = true;
          systemImageTypes = [ "google_apis_playstore" ];
          abiVersions = [ "x86_64" ];
        };
      in
      {
        devShells.emulator = pkgs.mkShell {
          packages = [ android.androidsdk pkgs.jdk21_headless pkgs.bun pkgs.nodejs_22 pkgs.gh pkgs.zip pkgs.unzip pkgs.python3 pkgs.apkeep ];
          RELEVANCE_APKEEP = "${pkgs.apkeep}/bin/apkeep";
          ANDROID_HOME = "${android.androidsdk}/libexec/android-sdk";
          ANDROID_SDK_ROOT = "${android.androidsdk}/libexec/android-sdk";
        };

        devShells.default = pkgs.mkShell {
          packages = with pkgs; [
            wrangler
            gh
            bun
            nodejs_22
            jdk21_headless
            apktool
            apksigner
            libwebp
            imagemagick
            python3
            apkeep
          ];
          # the official apkeep build doesn't run on NixOS
          RELEVANCE_APKEEP = "${pkgs.apkeep}/bin/apkeep";
        };
      });
}
