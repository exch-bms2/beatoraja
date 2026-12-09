# Linux PortAudio native library

`libjportaudio.so` can be built on Linux with:

```sh
sudo apt install build-essential curl openjdk-17-jdk libasound2-dev
./scripts/build-linux-jportaudio.sh
```

The script builds PortAudio as a static library and links it into
`natives/libjportaudio.so`, so the runtime does not need `libportaudio.so`.
ALSA itself is still loaded from the system package.

Use `ldd natives/libjportaudio.so` to confirm that `libportaudio.so` is not
listed. `libasound.so` is expected.
