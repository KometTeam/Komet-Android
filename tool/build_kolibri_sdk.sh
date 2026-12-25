#!/bin/sh
set -eu

root=$(cd "$(dirname "$0")/.." && pwd)
sdk="$root/external/kolibri-sdk"
ndk_version=27.0.12077973

[ -f "$sdk/scripts/build_android_aar.sh" ] || {
	echo "kolibri-sdk is missing: git submodule update --init external/kolibri-sdk" >&2
	exit 1
}

if [ -z "${ANDROID_HOME:-}" ]; then
	case "$(uname -s)" in
	Darwin) ANDROID_HOME="$HOME/Library/Android/sdk" ;;
	*) ANDROID_HOME="$HOME/Android/Sdk" ;;
	esac
fi
export ANDROID_HOME
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/$ndk_version"
export KOLIBRI_ABIS="${KOLIBRI_ABIS:-arm64-v8a,armeabi-v7a,x86_64,x86}"
export KOLIBRI_CALLS_ABIS="${KOLIBRI_CALLS_ABIS:-arm64-v8a,armeabi-v7a,x86_64}"

# libwebrtc for the ABIs with calls is fetched here, not by webrtc-sys-build: its download has no
# timeout and hung for good on a stalled connection. The archives are kept in a cache CI restores,
# and each cargo run is pointed at its ABI's copy through LK_CUSTOM_WEBRTC.
webrtc_cache=${KOMET_WEBRTC_CACHE:-$HOME/.cache/komet-webrtc}
media="$sdk/tools/android-media"
real_cargo=$(command -v cargo)

if [ -n "$KOLIBRI_CALLS_ABIS" ] && [ "${KOLIBRI_CALLS:-1}" != 0 ]; then
	"$real_cargo" fetch --locked --manifest-path "$media/Cargo.toml" >/dev/null
	version=$(awk '/^name = "webrtc-sys-build"$/ { getline; gsub(/[^0-9.]/, ""); print; exit }' "$media/Cargo.lock")
	source=$(ls -d "${CARGO_HOME:-$HOME/.cargo}"/registry/src/*/"webrtc-sys-build-$version" | head -1)
	tag=$(sed -n 's/^pub const WEBRTC_TAG: &str = "\(.*\)";$/\1/p' "$source/src/lib.rs")
	[ -n "$tag" ] || { echo "WEBRTC_TAG not found in webrtc-sys-build $version" >&2; exit 1; }

	for abi in $(echo "$KOLIBRI_CALLS_ABIS" | tr ',' ' '); do
		case "$abi" in
		arm64-v8a) arch=arm64 triple=aarch64-linux-android ;;
		armeabi-v7a) arch=arm triple=armv7-linux-androideabi ;;
		x86_64) arch=x64 triple=x86_64-linux-android ;;
		*) echo "no libwebrtc for $abi" >&2; exit 2 ;;
		esac
		name="android-$arch-release"
		dir="$webrtc_cache/$tag/$name"
		if [ ! -f "$dir/.complete" ]; then
			mkdir -p "$webrtc_cache/$tag"
			zip="$webrtc_cache/$tag/$name.zip"
			url="https://github.com/livekit/rust-sdks/releases/download/$tag/webrtc-$name.zip"
			attempt=1
			until curl -fsSL --connect-timeout 20 --speed-limit 20000 --speed-time 30 -C - -o "$zip" "$url" \
				&& unzip -tq "$zip" >/dev/null; do
				[ "$attempt" -lt 8 ] || { echo "libwebrtc download failed: $url" >&2; exit 1; }
				if ! unzip -tq "$zip" >/dev/null 2>&1 && [ -f "$zip" ] && [ "$(wc -c <"$zip")" -gt 0 ]; then
					echo "libwebrtc $name: attempt $attempt stopped, resuming" >&2
				fi
				attempt=$((attempt + 1))
				sleep 5
			done
			rm -rf "$dir" "$dir.tmp"
			mkdir -p "$dir.tmp"
			unzip -qo "$zip" -d "$dir.tmp"
			mv "$dir.tmp/$name" "$dir"
			rm -rf "$dir.tmp" "$zip"
			touch "$dir/.complete"
		fi
		export "KOMET_WEBRTC_$(echo "$triple" | tr 'a-z-' 'A-Z_')=$dir"
		jar="${CARGO_TARGET_DIR:-$media/target}/komet-webrtc/$name"
		mkdir -p "$jar"
		cp "$dir/libwebrtc.jar" "$jar/libwebrtc.jar"
	done

	shim=$(mktemp -d)
	trap 'rm -rf "$shim"' EXIT
	cat >"$shim/cargo" <<EOF
#!/bin/sh
target=
previous=
for argument in "\$@"; do
	[ "\$previous" = --target ] && target=\$argument
	previous=\$argument
done
if [ -n "\$target" ]; then
	variable=KOMET_WEBRTC_\$(echo "\$target" | tr 'a-z-' 'A-Z_')
	eval "custom=\\\${\$variable:-}"
	if [ -n "\$custom" ]; then export LK_CUSTOM_WEBRTC="\$custom"; else unset LK_CUSTOM_WEBRTC; fi
fi
exec "$real_cargo" "\$@"
EOF
	chmod +x "$shim/cargo"
	PATH="$shim:$PATH"
	export PATH
fi

sh "$sdk/scripts/build_android_aar.sh"
