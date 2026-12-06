package dev.cloudfl4re.monokit.model;

import java.util.List;
import java.util.UUID;

public record ControllerState(int groupDelay, boolean carouselEnabled, int carouselTicks, List<UUID> carouselMembers) {
    public static ControllerState defaults() {
        return new ControllerState(0, false, 5, List.of());
    }

    public ControllerState normalized() {
        return new ControllerState(
                Math.clamp(groupDelay, 0, 40),
                carouselEnabled,
                carouselTicks <= 0 ? 5 : Math.clamp(carouselTicks, 1, 40),
                carouselMembers == null ? List.of() : List.copyOf(carouselMembers));
    }

    public ControllerState withDelay(int ticks) {
        return new ControllerState(Math.clamp(ticks, 0, 40), carouselEnabled, carouselTicks, carouselMembers);
    }

    public ControllerState withCarousel(boolean enabled, int ticks, List<UUID> members) {
        return new ControllerState(groupDelay, enabled, Math.clamp(ticks, 1, 40), List.copyOf(members));
    }
}
