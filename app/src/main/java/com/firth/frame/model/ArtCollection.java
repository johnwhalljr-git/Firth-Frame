package com.firth.frame.model;

import java.util.Collections;
import java.util.List;

/**
 * A named gallery collection (e.g., "Family Photos", "Classic Paintings").
 */
public final class ArtCollection {
    public final String id;
    public final String title;
    public final String description;
    public final String badge;
    public final String coverUrl;
    public final boolean enabled;
    public final List<ArtItem> items;

    public ArtCollection(
            String id,
            String title,
            String description,
            String badge,
            String coverUrl,
            boolean enabled,
            List<ArtItem> items) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.badge = badge;
        this.coverUrl = coverUrl;
        this.enabled = enabled;
        this.items = items == null ? Collections.emptyList() : Collections.unmodifiableList(items);
    }
}
