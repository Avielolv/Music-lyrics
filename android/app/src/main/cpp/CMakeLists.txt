cmake_minimum_required(VERSION 3.22.1)
project(ffmpeg_bridge)

# FFmpeg LGPL (release ffmpeg-lgpl-n9.1-arm64-v8a de
# Avielolv/ffmpeg-android-build): los headers y las .so los descarga la
# tarea Gradle fetchFfmpeg antes de compilar. Solo se enlazan
# avcodec/avutil/swresample: avformat/avfilter del paquete dependen de
# libzmq.so, que no viene incluida, y no hacen falta para decodificar.
set(FFMPEG_DIR ${CMAKE_CURRENT_SOURCE_DIR}/ffmpeg)
set(JNILIBS_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

add_library(avutil SHARED IMPORTED)
set_target_properties(avutil PROPERTIES IMPORTED_LOCATION ${JNILIBS_DIR}/libavutil.so)
add_library(swresample SHARED IMPORTED)
set_target_properties(swresample PROPERTIES IMPORTED_LOCATION ${JNILIBS_DIR}/libswresample.so)
add_library(avformat SHARED IMPORTED)
set_target_properties(avformat PROPERTIES IMPORTED_LOCATION ${JNILIBS_DIR}/libavformat.so)
add_library(avcodec SHARED IMPORTED)
set_target_properties(avcodec PROPERTIES IMPORTED_LOCATION ${JNILIBS_DIR}/libavcodec.so)

add_library(ffmpeg_bridge SHARED ffmpeg_bridge.cpp dsp_engine.cpp)
target_include_directories(ffmpeg_bridge PRIVATE ${FFMPEG_DIR}/include)
target_link_libraries(ffmpeg_bridge avformat avcodec swresample avutil log)
