{
  description = "Butterfin — Rust core (UniFFI) + thin native Android & Android TV Jellyfin client";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
  };

  outputs = { self, nixpkgs }:
    let
      systems = [ "x86_64-linux" "aarch64-linux" ];
      forAllSystems = f: nixpkgs.lib.genAttrs systems (system: f system);
    in
    {
      devShells = forAllSystems (system:
        let
          pkgs = import nixpkgs {
            inherit system;
            config = {
              allowUnfree = true;
              android_sdk.accept_license = true;
            };
          };

          ndkVersion = "30.0.16248370";

          mkAndroidShell = { withEmulator ? false }:
            let
              androidComposition = pkgs.androidenv.composeAndroidPackages ({
                platformVersions = if withEmulator then [ "37.0" "36" ] else [ "37.0" ];
                buildToolsVersions = [ "37.0.0" ];
                includeNDK = true;
                ndkVersions = [ ndkVersion ];
                includeEmulator = withEmulator;
                includeSystemImages = withEmulator;
              } // pkgs.lib.optionalAttrs withEmulator {
                systemImageTypes = [ "android-tv" "google_apis_ps16k" ];
                abiVersions = [ "x86_64" ];
              });
              androidSdk = androidComposition.androidsdk;
            in
            pkgs.mkShell {
              packages = with pkgs; [
                androidSdk
                cargo-ndk
                cmake
                gradle_9
                jdk21
                just
                ktlint
                pkg-config
              ] ++ pkgs.lib.optionals withEmulator [
                libglvnd
                mesa
                vulkan-loader
                vulkan-tools
              ];

              ANDROID_HOME = "${androidSdk}/libexec/android-sdk";
              ANDROID_SDK_ROOT = "${androidSdk}/libexec/android-sdk";
              ANDROID_NDK_HOME = "${androidSdk}/libexec/android-sdk/ndk/${ndkVersion}";
              ANDROID_NDK_ROOT = "${androidSdk}/libexec/android-sdk/ndk/${ndkVersion}";
              JAVA_HOME = "${pkgs.jdk21.home}";

              shellHook = ''
                export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
                ${pkgs.lib.optionalString withEmulator ''
                  export PATH="$ANDROID_HOME/emulator:$PATH"
                  export BUTTERFIN_EMU_MESA="${pkgs.mesa}"
                  export BUTTERFIN_EMU_GPU_LD_PATH="${pkgs.libglvnd}/lib:${pkgs.mesa}/lib:${pkgs.vulkan-loader}/lib"
                ''}
              '';
            };
        in
        {
          default = mkAndroidShell { };
          emulator = mkAndroidShell { withEmulator = true; };
        });
    };
}
