# Voice engine

Bridge between the keyboard and [tinyasr](https://github.com/dkaraush/tinyasr) (Apache 2.0), which turns speech into
text on the phone. No audio or text leaves the device.

The built libraries are committed in `app/src/oscar/jniLibs`, so building the app does not need Rust. After changing
anything here, push the branch: the "Voice engine" workflow tests it, measures its accuracy, and uploads new
libraries as the `voice-libs` artifact. Copy those into `app/src/oscar/jniLibs`.

The model files are downloaded by `VoicePack.kt` on first use, from the same tinyasr commit as in `Cargo.toml`.
