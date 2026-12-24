package com.firth.frame.model;

/**
 * A single artwork or family photo displayed in Firth Frame.
 */
public final class ArtItem {
    public final String id;
    public final String title;
    public final String subtitle;
    public final String imageUrl;
    /** Optional fallback color hex (e.g. 0xFF2D4A53) for offline procedural art. */
    public final int fallbackColor;

    public ArtItem(String id, String title, String subtitle, String imageUrl, int fallbackColor) {
        this.id = id;
        this.title = title;
        this.subtitle = subtitle;
        this.imageUrl = imageUrl;
        this.fallbackColor = fallbackColor;
    }
}
