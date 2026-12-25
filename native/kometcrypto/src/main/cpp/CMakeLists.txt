cmake_minimum_required(VERSION 3.22.1)
project(komet_crypto_android C)

if(NOT DEFINED KOMET_CRYPTO_DIR)
    message(FATAL_ERROR "KOMET_CRYPTO_DIR must point to komet-crypto-core")
endif()

add_subdirectory(${KOMET_CRYPTO_DIR} komet_crypto_core)

add_library(komet_crypto_android SHARED komet_crypto_jni.c)
target_link_libraries(komet_crypto_android PRIVATE komet_crypto_static)
target_compile_features(komet_crypto_android PRIVATE c_std_99)
target_compile_options(komet_crypto_android PRIVATE
    -Oz -Wall -Wextra -Wpedantic
    -fvisibility=hidden -ffunction-sections -fdata-sections
)
target_link_options(komet_crypto_android PRIVATE -Wl,--gc-sections)
