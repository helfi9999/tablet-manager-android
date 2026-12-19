package de.tabletmanager.client;

import java.util.Objects;

/** A settings save must not navigate away from the currently displayed VIS view. */
final class NavigationPolicy {
    static boolean addressChanged(String previous,String next) {
        return !Objects.equals(previous,next);
    }

    static boolean loadOnSave(String previous,String next,boolean validNext) {
        return validNext&&addressChanged(previous,next);
    }
}
