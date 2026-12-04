package dev.rosepods.coloros;

import java.util.Locale;

enum Headset {
    OPENFEEL("ROSE OpenFeel", android.R.drawable.presence_audio_online, 0x6f0e7161),
    CERAMICS_U("ROSE CERAMICS-U", android.R.drawable.presence_audio_away, 0x6f0e7162);

    final String label;
    final int imageId;
    final int previousImageId;

    Headset(String label, int imageId, int previousImageId) {
        this.label = label;
        this.imageId = imageId;
        this.previousImageId = previousImageId;
    }

    static Headset fromName(String name) {
        if (name == null) return null;
        return switch (name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "")) {
            case "roseopenfeel", "roseselsaopenfeel", "openfeel",
                    "roseopenfree", "roseselsaopenfree", "openfree" -> OPENFEEL;
            case "roseceramicsu", "roseselsaceramicsu", "ceramicsu",
                    "roseceramicsuhsc2710", "ceramicsuhsc2710" -> CERAMICS_U;
            default -> null;
        };
    }
}
