package de.tabletmanager.client;

import java.util.List;

/** Choose only already-validated private Wi-Fi networks; avoid arbitrary ambiguous fallback. */
final class WifiSelectionPolicy {
    static <T> T choose(List<T> eligible,T previous,T active){
        if(previous!=null&&eligible.contains(previous))return previous;
        if(active!=null&&eligible.contains(active))return active;
        return eligible.size()==1?eligible.get(0):null;
    }
}
