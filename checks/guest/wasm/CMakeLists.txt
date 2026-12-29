cmake_minimum_required(VERSION 3.22)
project(NearTalkSpeech LANGUAGES C CXX)
if(NOT EMSCRIPTEN OR NOT EXISTS "${WHISPER_SOURCE}/include/whisper.h")
    message(FATAL_ERROR "Use emcmake and set WHISPER_SOURCE to the whisper.cpp v1.9.6 checkout")
endif()
# GitHub Pages does not provide COOP/COEP. Avoid the upstream demo's
# unconditional -pthread and build just ggml and the transcription library.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(CMAKE_CXX_STANDARD 17)
# Older emcmake toolchains report "x86" to CMake even for wasm32.
set(CMAKE_SYSTEM_PROCESSOR wasm32)
add_compile_options(-msimd128 -O3
    "-ffile-prefix-map=${WHISPER_SOURCE}=whisper.cpp"
    "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}=src"
    "-ffile-prefix-map=${CMAKE_CURRENT_BINARY_DIR}=build")
add_subdirectory("${WHISPER_SOURCE}/ggml" ggml EXCLUDE_FROM_ALL)
# One CPU backend, no cross-device copies. Reduce the scheduler's initial
# cross-backend reservation. Graph input arrays still grow as required.
target_compile_definitions(ggml-base PRIVATE GGML_SCHED_MAX_SPLIT_INPUTS=2)
# Upstream preallocates two 448 x 51865 float matrices for a long prompt.
# Our short language prompt (no history) and greedy, one-token steps only
# need a small initial batch. Keep the model, KV window and output unchanged.
# Both the vector and graph allocator can still grow on demand.
file(READ "${WHISPER_SOURCE}/src/whisper.cpp" transcription)
foreach(original IN ITEMS
    "state->logits.reserve(ctx->vocab.n_vocab * ctx->model.hparams.n_text_ctx)"
    "const int n_tokens = hparams.n_text_ctx")
    string(FIND "${transcription}" "${original}" position)
    if(position LESS 0)
        message(FATAL_ERROR "Unexpected whisper.cpp version")
    endif()
endforeach()
string(REPLACE "state->logits.reserve(ctx->vocab.n_vocab * ctx->model.hparams.n_text_ctx)"
               "state->logits.reserve(ctx->vocab.n_vocab * 24)" transcription "${transcription}")
string(REPLACE "const int n_tokens = hparams.n_text_ctx"
               "const int n_tokens = 24" transcription "${transcription}")
file(CONFIGURE OUTPUT "${CMAKE_CURRENT_BINARY_DIR}/guest-whisper.cpp" CONTENT "${transcription}" @ONLY)
add_executable(runtime
    recognizer.cpp
    "${CMAKE_CURRENT_BINARY_DIR}/guest-whisper.cpp"
    "${WHISPER_SOURCE}/src/aneforge/whisper-aneforge.cpp")
target_include_directories(runtime PRIVATE "${WHISPER_SOURCE}/include" "${WHISPER_SOURCE}/src")
target_compile_definitions(runtime PRIVATE WHISPER_VERSION="1.9.6")
target_link_libraries(runtime PRIVATE ggml)
target_link_options(runtime PRIVATE
    -O1 -msimd128 --no-entry -sSTACK_SIZE=5242880 -sALLOW_MEMORY_GROWTH=1
    -sMAXIMUM_MEMORY=536870912 -sFILESYSTEM=0 -sDYNAMIC_EXECUTION=0
    -sENVIRONMENT=worker -sMODULARIZE=1 -sEXPORT_NAME=nearTalkEngine
    -sINCOMING_MODULE_JS_API=wasmBinary,print,printErr
    -sEXPORTED_FUNCTIONS=_malloc,_free,_load_model,_transcribe
    -sEXPORTED_RUNTIME_METHODS=HEAPU8,HEAPF32,UTF8ToString)
