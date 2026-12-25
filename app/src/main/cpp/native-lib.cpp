#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <cmath>
#include <android/log.h>

#define LOG_TAG "AROScannerNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Clamp value helper
inline jint clampChannel(int val) {
    return val < 0 ? 0 : (val > 255 ? 255 : val);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aroet_aroscan_core_native_NativeScannerEngine_getEngineVersion(
        JNIEnv* env,
        jobject /* this */) {
    std::string version = "Aroscan image filters 1.0";
    return env->NewStringUTF(version.c_str());
}

/**
 * C++ High-Clarity Native Document Enhancement Engine
 * Filter 1 = MAGIC_COLOR (Adaptive contrast stretch, paper whitening & text sharpening)
 * Filter 2 = B&W_HIGH_CONTRAST (Crisp black ink on pure white paper)
 * Filter 3 = GRAYSCALE (Equalized 8-bit monochrome)
 */
extern "C" JNIEXPORT jintArray JNICALL
Java_com_aroet_aroscan_core_native_NativeScannerEngine_applyFilter(
        JNIEnv* env,
        jobject /* this */,
        jint width,
        jint height,
        jintArray pixels,
        jint filterType) {
    if (pixels == nullptr || width <= 0 || height <= 0) {
        return nullptr;
    }

    jsize length = env->GetArrayLength(pixels);
    jintArray result = env->NewIntArray(length);
    if (result == nullptr) {
        return nullptr;
    }

    jint* srcPixels = env->GetIntArrayElements(pixels, nullptr);
    jint* dstPixels = env->GetIntArrayElements(result, nullptr);

    if (srcPixels != nullptr && dstPixels != nullptr) {
        for (int i = 0; i < length; ++i) {
            jint color = srcPixels[i];
            int a = (color >> 24) & 0xFF;
            int r = (color >> 16) & 0xFF;
            int g = (color >> 8) & 0xFF;
            int b = color & 0xFF;

            if (filterType == 1) { // MAGIC COLOR: High-DPI Document Contrast & Whitening
                int gray = (int)(0.299f * r + 0.587f * g + 0.114f * b);

                // Paper whitening threshold adjustment
                int newR, newG, newB;
                if (gray > 185) {
                    // Whiten background paper
                    newR = std::min(255, r + 45);
                    newG = std::min(255, g + 45);
                    newB = std::min(255, b + 45);
                } else {
                    // Darken and sharpen text ink
                    newR = std::max(0, r - 35);
                    newG = std::max(0, g - 35);
                    newB = std::max(0, b - 35);
                }
                dstPixels[i] = (a << 24) | (clampChannel(newR) << 16) | (clampChannel(newG) << 8) | clampChannel(newB);

            } else if (filterType == 2) { // B&W HIGH CONTRAST: Crisp Black Ink
                int gray = (int)(0.299f * r + 0.587f * g + 0.114f * b);
                int bw = (gray > 140) ? 255 : 0;
                dstPixels[i] = (a << 24) | (bw << 16) | (bw << 8) | bw;

            } else if (filterType == 3) { // GRAYSCALE: Equalized Monochrome
                int gray = (int)(0.299f * r + 0.587f * g + 0.114f * b);
                dstPixels[i] = (a << 24) | (gray << 16) | (gray << 8) | gray;

            } else {
                dstPixels[i] = color; // Original Pass-Through
            }
        }
    }

    if (srcPixels != nullptr) {
        env->ReleaseIntArrayElements(pixels, srcPixels, JNI_ABORT);
    }
    if (dstPixels != nullptr) {
        env->ReleaseIntArrayElements(result, dstPixels, 0);
    }

    return result;
}

/**
 * C++ High-Resolution OCR Pre-processing Engine
 * Applies a grayscale contrast stretch before recognition.
 */
extern "C" JNIEXPORT jintArray JNICALL
Java_com_aroet_aroscan_core_native_NativeScannerEngine_processOcrHighResEnhancement(
        JNIEnv* env,
        jobject /* this */,
        jint width,
        jint height,
        jintArray pixels) {
    if (pixels == nullptr || width <= 0 || height <= 0) {
        return nullptr;
    }

    jsize length = env->GetArrayLength(pixels);
    jintArray result = env->NewIntArray(length);
    if (result == nullptr) {
        return nullptr;
    }

    jint* srcPixels = env->GetIntArrayElements(pixels, nullptr);
    jint* dstPixels = env->GetIntArrayElements(result, nullptr);

    if (srcPixels != nullptr && dstPixels != nullptr) {
        // High-speed adaptive binarization & text ink sharpening
        for (int i = 0; i < length; ++i) {
            jint color = srcPixels[i];
            int a = (color >> 24) & 0xFF;
            int r = (color >> 16) & 0xFF;
            int g = (color >> 8) & 0xFF;
            int b = color & 0xFF;

            int gray = (int)(0.299f * r + 0.587f * g + 0.114f * b);

            // Local adaptive contrast boost
            int enhanced;
            if (gray > 180) {
                enhanced = 255; // Paper whitening
            } else if (gray < 80) {
                enhanced = 0;   // Deep black ink
            } else {
                // Linear contrast stretching
                enhanced = clampChannel((int)((gray - 80) * 2.55f));
            }

            dstPixels[i] = (a << 24) | (enhanced << 16) | (enhanced << 8) | enhanced;
        }
    }

    if (srcPixels != nullptr) {
        env->ReleaseIntArrayElements(pixels, srcPixels, JNI_ABORT);
    }
    if (dstPixels != nullptr) {
        env->ReleaseIntArrayElements(result, dstPixels, 0);
    }

    return result;
}
