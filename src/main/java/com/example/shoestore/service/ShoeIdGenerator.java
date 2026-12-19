package com.example.shoestore.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.UUID;

public final class ShoeIdGenerator {

    private ShoeIdGenerator() {
    }

    public static String generate(String shoeName) {
        String base = Normalizer.normalize(
                        shoeName == null ? "" : shoeName,
                        Normalizer.Form.NFD
                )
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");

        if (base.isEmpty()) {
            base = "shoe";
        }
        if (base.length() > 40) {
            base = base.substring(0, 40).replaceAll("-+$", "");
        }

        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        return base + "-" + suffix;
    }
}
