{
  description = "autentigo dev environment";

  inputs = {
    nixpkgs.url = "github:nixos/nixpkgs/nixos-unstable";
    flake-utils = {
      url = "github:numtide/flake-utils";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = { self, nixpkgs, flake-utils, ... }:
    flake-utils.lib.eachDefaultSystem (system:
      let
        pkgs = import nixpkgs { inherit system; };
        jdk = pkgs.temurin-bin-21;
      in {
        devShells.default = pkgs.mkShell {
          packages = with pkgs; [
            jdk
            (sbt.override { jre = jdk; })
            scala-cli
            metals
            scalafmt

            protobuf
            grpcurl
            buf

            podman-compose
            pkg-config
            curl
            jq
            git
            just
            just
          ];

          JAVA_HOME = "${jdk}";

          shellHook = ''
            podman_sock="''${XDG_RUNTIME_DIR:-/run/user/$(id -u)}/podman/podman.sock"
            if [ -S "$podman_sock" ]; then
              export DOCKER_HOST="unix://$podman_sock"
            fi
          '';
        };
      }
    );
}
