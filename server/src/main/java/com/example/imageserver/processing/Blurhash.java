package com.example.imageserver.processing;

import java.awt.image.BufferedImage;

/**
 * Encoder for <a href="https://blurha.sh">Blurhash</a>: a short string (~30 characters)
 * the client can use to draw a blurry preview before the image has loaded.
 * In Vue e.g. with the npm package {@code blurhash} ({@code decode(hash, 32, 32)} onto a canvas).
 */
final class Blurhash {

    private static final String BASE83 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#$%*+,-.:;=?@[]^_{|}~";

    private Blurhash() {
    }

    record Result(String hash, String averageColor) {
    }

    /** Expects a small image (e.g. 32x32); larger ones work but are slower. */
    static Result encode(BufferedImage image, int componentsX, int componentsY) {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] rgb = image.getRGB(0, 0, width, height, null, 0, width);
        double[] linR = new double[rgb.length];
        double[] linG = new double[rgb.length];
        double[] linB = new double[rgb.length];
        for (int i = 0; i < rgb.length; i++) {
            linR[i] = srgbToLinear((rgb[i] >> 16) & 0xFF);
            linG[i] = srgbToLinear((rgb[i] >> 8) & 0xFF);
            linB[i] = srgbToLinear(rgb[i] & 0xFF);
        }

        double[][] factors = new double[componentsX * componentsY][3];
        for (int j = 0; j < componentsY; j++) {
            for (int i = 0; i < componentsX; i++) {
                double normalisation = (i == 0 && j == 0) ? 1 : 2;
                double r = 0, g = 0, b = 0;
                for (int y = 0; y < height; y++) {
                    double cosY = Math.cos(Math.PI * j * y / height);
                    for (int x = 0; x < width; x++) {
                        double basis = Math.cos(Math.PI * i * x / width) * cosY;
                        int idx = y * width + x;
                        r += basis * linR[idx];
                        g += basis * linG[idx];
                        b += basis * linB[idx];
                    }
                }
                double scale = normalisation / (width * height);
                factors[j * componentsX + i] = new double[]{r * scale, g * scale, b * scale};
            }
        }

        StringBuilder hash = new StringBuilder();
        hash.append(base83((componentsX - 1) + (componentsY - 1) * 9, 1));

        double maxValue;
        if (factors.length > 1) {
            double actualMax = 0;
            for (int k = 1; k < factors.length; k++) {
                for (double v : factors[k]) actualMax = Math.max(actualMax, Math.abs(v));
            }
            int quantisedMax = (int) Math.max(0, Math.min(82, Math.floor(actualMax * 166 - 0.5)));
            maxValue = (quantisedMax + 1) / 166.0;
            hash.append(base83(quantisedMax, 1));
        } else {
            maxValue = 1;
            hash.append(base83(0, 1));
        }

        double[] dc = factors[0];
        int dcValue = (linearToSrgb(dc[0]) << 16) + (linearToSrgb(dc[1]) << 8) + linearToSrgb(dc[2]);
        hash.append(base83(dcValue, 4));

        for (int k = 1; k < factors.length; k++) {
            hash.append(base83(encodeAc(factors[k], maxValue), 2));
        }

        String average = String.format("#%02x%02x%02x", linearToSrgb(dc[0]), linearToSrgb(dc[1]), linearToSrgb(dc[2]));
        return new Result(hash.toString(), average);
    }

    private static int encodeAc(double[] value, double maxValue) {
        int r = quantise(value[0] / maxValue);
        int g = quantise(value[1] / maxValue);
        int b = quantise(value[2] / maxValue);
        return r * 19 * 19 + g * 19 + b;
    }

    private static int quantise(double v) {
        return (int) Math.max(0, Math.min(18, Math.floor(signPow(v, 0.5) * 9 + 9.5)));
    }

    private static double signPow(double v, double exp) {
        return Math.copySign(Math.pow(Math.abs(v), exp), v);
    }

    private static double srgbToLinear(int value) {
        double v = value / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static int linearToSrgb(double value) {
        double v = Math.max(0, Math.min(1, value));
        return v <= 0.0031308
                ? (int) Math.round(v * 12.92 * 255)
                : (int) Math.round((1.055 * Math.pow(v, 1 / 2.4) - 0.055) * 255);
    }

    private static String base83(int value, int length) {
        char[] result = new char[length];
        for (int i = 1; i <= length; i++) {
            int digit = (int) (value / Math.pow(83, length - i)) % 83;
            result[i - 1] = BASE83.charAt(digit);
        }
        return new String(result);
    }
}
