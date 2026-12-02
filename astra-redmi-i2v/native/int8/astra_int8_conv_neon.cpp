#include <cstdint>

#if defined(__aarch64__) && defined(__ARM_NEON)
#include <arm_neon.h>
#define ASTRA_NEON 1
#else
#define ASTRA_NEON 0
#endif

// INT8 x INT8 -> INT32 accumulation for a 1x1 convolution.
// Layouts:
//   input:  [Cin, H, W] in CHW order
//   weight: [Cout, Cin] in row-major order
//   output: [Cout, H*W] in row-major order
//
// On AArch64, NEON processes eight spatial positions per iteration.
// Other targets use the scalar fallback. No quantization/dequantization
// is performed here; callers apply per-output-channel weight scales,
// input scale, and optional bias after accumulation.

extern "C" void astra_conv1x1_int8(
    const int8_t* input,
    const int8_t* weight,
    int32_t* output,
    int Cin,
    int Cout,
    int H,
    int W
) {
    const int spatial = H * W;

    for (int oc = 0; oc < Cout; ++oc) {
        const int8_t* w = weight + oc * Cin;
        int32_t* out = output + oc * spatial;
        int p = 0;

#if ASTRA_NEON
        for (; p + 8 <= spatial; p += 8) {
            int32x4_t acc_lo = vdupq_n_s32(0);
            int32x4_t acc_hi = vdupq_n_s32(0);

            for (int ic = 0; ic < Cin; ++ic) {
                const int8_t* x = input + ic * spatial + p;
                const int8x8_t xv = vld1_s8(x);
                const int8x8_t wv = vdup_n_s8(w[ic]);
                const int16x8_t product = vmull_s8(xv, wv);

                acc_lo = vaddw_s16(acc_lo, vget_low_s16(product));
                acc_hi = vaddw_s16(acc_hi, vget_high_s16(product));
            }

            vst1q_s32(out + p, acc_lo);
            vst1q_s32(out + p + 4, acc_hi);
        }
#endif

        for (; p < spatial; ++p) {
            int32_t acc = 0;
            for (int ic = 0; ic < Cin; ++ic) {
                acc += static_cast<int32_t>(input[ic * spatial + p]) *
                       static_cast<int32_t>(w[ic]);
            }
            out[p] = acc;
        }
    }
}
