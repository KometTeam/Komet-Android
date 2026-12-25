cmake_minimum_required(VERSION 3.22.1)
project(komet_opus_android C)

get_filename_component(OPUS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../external/opus ABSOLUTE)
include(${OPUS_DIR}/opus_functions.cmake)

get_opus_sources(CELT_SOURCES ${OPUS_DIR}/celt_sources.mk CELT_SOURCES)
get_opus_sources(CELT_SOURCES_ARM ${OPUS_DIR}/celt_sources.mk CELT_SOURCES_ARM)
get_opus_sources(CELT_SOURCES_ARM_NEON_INTR ${OPUS_DIR}/celt_sources.mk CELT_SOURCES_ARM_NEON_INTR)
get_opus_sources(SILK_SOURCES ${OPUS_DIR}/silk_sources.mk SILK_SOURCES)
get_opus_sources(SILK_SOURCES_FLOAT ${OPUS_DIR}/silk_sources.mk SILK_SOURCES_FLOAT)
get_opus_sources(SILK_SOURCES_FIXED ${OPUS_DIR}/silk_sources.mk SILK_SOURCES_FIXED)
get_opus_sources(SILK_SOURCES_ARM_NEON_INTR ${OPUS_DIR}/silk_sources.mk SILK_SOURCES_ARM_NEON_INTR)
get_opus_sources(SILK_SOURCES_FIXED_ARM_NEON_INTR ${OPUS_DIR}/silk_sources.mk SILK_SOURCES_FIXED_ARM_NEON_INTR)
get_opus_sources(OPUS_SOURCES ${OPUS_DIR}/opus_sources.mk OPUS_SOURCES)
get_opus_sources(OPUS_SOURCES_FLOAT ${OPUS_DIR}/opus_sources.mk OPUS_SOURCES_FLOAT)

list(TRANSFORM CELT_SOURCES PREPEND ${OPUS_DIR}/)
list(TRANSFORM CELT_SOURCES_ARM PREPEND ${OPUS_DIR}/)
list(TRANSFORM CELT_SOURCES_ARM_NEON_INTR PREPEND ${OPUS_DIR}/)
list(TRANSFORM SILK_SOURCES PREPEND ${OPUS_DIR}/)
list(TRANSFORM SILK_SOURCES_FLOAT PREPEND ${OPUS_DIR}/)
list(TRANSFORM SILK_SOURCES_FIXED PREPEND ${OPUS_DIR}/)
list(TRANSFORM SILK_SOURCES_ARM_NEON_INTR PREPEND ${OPUS_DIR}/)
list(TRANSFORM SILK_SOURCES_FIXED_ARM_NEON_INTR PREPEND ${OPUS_DIR}/)
list(TRANSFORM OPUS_SOURCES PREPEND ${OPUS_DIR}/)
list(TRANSFORM OPUS_SOURCES_FLOAT PREPEND ${OPUS_DIR}/)

set(OPUS_ALL_SOURCES ${CELT_SOURCES} ${SILK_SOURCES} ${OPUS_SOURCES} ${OPUS_SOURCES_FLOAT})

# The same split the original's Android.mk makes: 32-bit ARM runs fixed point with NEON,
# everything else runs the plain float code. The hand-written ARM assembly it also adds
# is left out; the intrinsics produce the same bitstream.
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    list(APPEND OPUS_ALL_SOURCES
        ${SILK_SOURCES_FIXED}
        ${CELT_SOURCES_ARM}
        ${CELT_SOURCES_ARM_NEON_INTR}
        ${SILK_SOURCES_ARM_NEON_INTR}
        ${SILK_SOURCES_FIXED_ARM_NEON_INTR})
    set(OPUS_ARCH_DEFINITIONS
        FIXED_POINT
        OPUS_ARM_MAY_HAVE_NEON_INTR
        OPUS_ARM_PRESUME_NEON_INTR)
    set(OPUS_SILK_VARIANT ${OPUS_DIR}/silk/fixed)
else()
    list(APPEND OPUS_ALL_SOURCES ${SILK_SOURCES_FLOAT})
    set(OPUS_ARCH_DEFINITIONS "")
    set(OPUS_SILK_VARIANT ${OPUS_DIR}/silk/float)
endif()

add_library(komet_libopus STATIC ${OPUS_ALL_SOURCES})
set_target_properties(komet_libopus PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(komet_libopus
    PUBLIC ${OPUS_DIR}/include
    PRIVATE ${OPUS_DIR} ${OPUS_DIR}/src ${OPUS_DIR}/celt ${OPUS_DIR}/silk ${OPUS_SILK_VARIANT}
)
target_compile_definitions(komet_libopus PRIVATE
    OPUS_BUILD
    USE_ALLOCA
    HAVE_LRINT
    HAVE_LRINTF
    PACKAGE_VERSION="1.3.1"
    ${OPUS_ARCH_DEFINITIONS}
)
target_compile_options(komet_libopus PRIVATE
    -O2 -fno-math-errno -w
    -fvisibility=hidden -ffunction-sections -fdata-sections
)

add_library(komet_opus_android SHARED opus_jni.c)
target_link_libraries(komet_opus_android PRIVATE komet_libopus)
target_compile_features(komet_opus_android PRIVATE c_std_99)
target_compile_options(komet_opus_android PRIVATE
    -O2 -Wall -Wextra -Wpedantic
    -fvisibility=hidden -ffunction-sections -fdata-sections
)
target_link_options(komet_opus_android PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
