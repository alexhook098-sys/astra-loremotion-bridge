package com.astra.publicapp;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Declarative catalog for user-launched creative services. No page automation is registered here. */
public final class ServiceRegistry {
    private ServiceRegistry() {}

    public static final class Service {
        public final String id;
        public final String name;
        public final String category;
        public final String description;
        public final String startUrl;

        private Service(String id, String name, String category, String description, String startUrl) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.description = description;
            this.startUrl = startUrl;
        }
    }

    private static final List<Service> SERVICES = Collections.unmodifiableList(Arrays.asList(
            new Service("google-flow", "Google Flow", "VIDEO", "Создание видео и сцен · аккаунт 1", "https://flow.google/"),
            new Service("google-flow-2", "Google Flow 2", "VIDEO", "Создание видео и сцен · отдельный аккаунт", "https://flow.google/"),
            new Service("pixverse", "PixVerse", "VIDEO", "Видео и анимация", "https://pixverse.ai/"),
            new Service("perchance", "Perchance", "CREATIVE TOOLS", "Творческие генераторы", "https://perchance.org/")
    ));

    public static List<Service> all() {
        return SERVICES;
    }
}
