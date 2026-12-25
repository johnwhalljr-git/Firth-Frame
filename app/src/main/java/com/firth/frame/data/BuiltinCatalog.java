package com.firth.frame.data;

import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.ArtItem;
import com.firth.frame.model.RemoteConfig;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Built-in fallback gallery so Firth Frame works offline immediately after install,
 * even before the remote GitHub catalog is configured or reachable.
 */
public final class BuiltinCatalog {

    private BuiltinCatalog() {}

    public static RemoteConfig createFallback() {
        List<ArtItem> classics = Arrays.asList(
                new ArtItem(
                        "starry_night",
                        "The Starry Night",
                        "Vincent van Gogh",
                        "asset://offline/classic_starry.jpg",
                        0xFF1F3247
                ),
                new ArtItem(
                        "oak_alley_offline",
                        "Oak Alley Plantation",
                        "Vacherie, Louisiana",
                        "asset://offline/southern_oaks.jpg",
                        0xFF2E473B
                ),
                new ArtItem(
                        "coastal_offline",
                        "The Herring Net",
                        "Winslow Homer",
                        "asset://offline/coastal_sun.jpg",
                        0xFF2B4154
                )
        );

        List<ArtItem> landscapes = Arrays.asList(
                new ArtItem(
                        "yosemite",
                        "Valley of the Yosemite",
                        "Albert Bierstadt",
                        "https://upload.wikimedia.org/wikipedia/commons/thumb/5/59/Albert_Bierstadt_-_Valley_of_the_Yosemite_-_Google_Art_Project.jpg/1920px-Albert_Bierstadt_-_Valley_of_the_Yosemite_-_Google_Art_Project.jpg",
                        0xFF4A3F32
                ),
                new ArtItem(
                        "oxbow",
                        "The Oxbow",
                        "Thomas Cole",
                        "https://upload.wikimedia.org/wikipedia/commons/thumb/b/b4/Cole_Thomas_The_Oxbow_%28The_Connecticut_River_near_Northampton_1836%29.jpg/1920px-Cole_Thomas_The_Oxbow_%28The_Connecticut_River_near_Northampton_1836%29.jpg",
                        0xFF334232
                )
        );

        List<ArtCollection> collections = Arrays.asList(
                new ArtCollection(
                        "classics",
                        "Classic Paintings",
                        "Timeless museum favorites",
                        "Built-in",
                        classics.get(0).imageUrl,
                        true,
                        classics
                ),
                new ArtCollection(
                        "landscapes",
                        "Scenic Landscapes",
                        "Peaceful nature & vistas",
                        "Built-in",
                        landscapes.get(0).imageUrl,
                        true,
                        landscapes
                )
        );

        return new RemoteConfig(
                "Art & Family Photos for Your TV",
                null,
                RemoteConfig.FeatureFlags.defaults(),
                RemoteConfig.DefaultSettings.defaults(),
                collections,
                null
        );
    }

    public static List<ArtItem> resolveItems(RemoteConfig config, String collectionId) {
        if (config == null || config.collections.isEmpty()) {
            return createFallback().collections.get(0).items;
        }
        for (ArtCollection col : config.collections) {
            if (col.id.equals(collectionId) && !col.items.isEmpty()) {
                return col.items;
            }
        }
        return config.collections.get(0).items;
    }
}
