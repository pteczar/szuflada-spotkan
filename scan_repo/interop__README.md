# Testing against BoringSSL

`bssl_spake2.c` runs one side of a SPAKE2 exchange with BoringSSL's own
`SPAKE2_*` functions; `BoringSslInteropTest` runs the other side with this
library and checks that both get the same key.

## Build the helper (Linux, macOS, or WSL on Windows)

```sh
git clone --depth 1 https://github.com/google/boringssl.git
cmake -S boringssl -B boringssl/build -DCMAKE_BUILD_TYPE=Release
cmake --build boringssl/build --target crypto -j
gcc -O2 -I boringssl/include -c interop/bssl_spake2.c -o bssl_spake2.o
g++ bssl_spake2.o boringssl/build/libcrypto.a -lpthread -o bssl_spake2   # BoringSSL is C++
```

## Run the tests with it

```sh
BSSL_SPAKE2=/path/to/bssl_spake2 ./gradlew test
# Windows, helper built in WSL:
#   set BSSL_SPAKE2=wsl.exe -d Ubuntu -- /home/<you>/bssl_spake2
```
