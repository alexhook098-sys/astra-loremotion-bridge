#include <jni.h>
#include <cstdint>
#include <vector>
#include <chrono>
#include <sstream>
#include <algorithm>
#include <cstdlib>

extern "C" void astra_conv1x1_int8(
    const int8_t*, const int8_t*, int32_t*, int, int, int, int
);

extern "C" JNIEXPORT jstring JNICALL
Java_com_astra_redmii2v_NeonProbeActivity_nativeNeonProbe(JNIEnv* env, jobject) {
    constexpr int CIN = 1152;
    constexpr int COUT = 5760;
    constexpr int H = 8;
    constexpr int W = 8;
    constexpr int S = H * W;

    std::vector<int8_t> input(static_cast<size_t>(CIN) * S);
    std::vector<int8_t> weights(static_cast<size_t>(COUT) * CIN);
    std::vector<int32_t> actual(static_cast<size_t>(COUT) * S);
    std::vector<int32_t> reference(static_cast<size_t>(COUT) * S);

    for (size_t i = 0; i < input.size(); ++i)
        input[i] = static_cast<int8_t>(static_cast<int>((i * 17 + 13) % 255) - 127);
    for (size_t i = 0; i < weights.size(); ++i)
        weights[i] = static_cast<int8_t>(static_cast<int>((i * 29 + 7) % 255) - 127);

    const auto start = std::chrono::steady_clock::now();
    astra_conv1x1_int8(input.data(), weights.data(), actual.data(), CIN, COUT, H, W);
    const auto stop = std::chrono::steady_clock::now();

    int mismatches = 0;
    int32_t maxDiff = 0;
    for (int oc = 0; oc < COUT; ++oc) {
        const int8_t* w = weights.data() + static_cast<size_t>(oc) * CIN;
        for (int p = 0; p < S; ++p) {
            int32_t sum = 0;
            for (int ic = 0; ic < CIN; ++ic)
                sum += static_cast<int32_t>(input[static_cast<size_t>(ic) * S + p]) *
                       static_cast<int32_t>(w[ic]);
            reference[static_cast<size_t>(oc) * S + p] = sum;
            const int32_t diff = std::abs(actual[static_cast<size_t>(oc) * S + p] - sum);
            if (diff != 0) ++mismatches;
            maxDiff = std::max(maxDiff, diff);
        }
    }

    const double ms = std::chrono::duration<double, std::milli>(stop - start).count();
    std::ostringstream out;
    out << "ASTRA NEON INT8 JNI TEST\n";
    out << "ABI: arm64-v8a\n";
#if defined(__aarch64__) && defined(__ARM_NEON)
    out << "NEON_COMPILED: YES\n";
#else
    out << "NEON_COMPILED: NO (scalar fallback)\n";
#endif
    out << "SHAPE: Cin=" << CIN << ", Cout=" << COUT << ", H=W=8\n";
    out << "KERNEL_TIME_MS: " << ms << "\n";
    out << "MISMATCHES: " << mismatches << "\n";
    out << "MAX_ABS_DIFF: " << maxDiff << "\n";
    out << "BIT_EXACT: " << (mismatches == 0 ? "YES" : "NO") << "\n";
    out << "NOTE: standalone JNI kernel test; not yet connected to a neural model layer.\n";
    return env->NewStringUTF(out.str().c_str());
}
