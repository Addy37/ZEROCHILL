package com.webapp.crazyshit;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;

/** Existing cards retain their relative order until they leave their section. */
final class SmartCacheDashboardOrder {
    private SmartCacheDashboardOrder(){}
    static <T> ArrayList<T> retain(List<T> previous,List<T> current){
        LinkedHashSet<T> remaining=new LinkedHashSet<>(current);
        ArrayList<T> result=new ArrayList<>();
        for(T key:previous)if(remaining.remove(key))result.add(key);
        result.addAll(remaining);return result;
    }
}
