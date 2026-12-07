package ru.ssau.autoreview.analysis;

import java.util.Map;

record ComplexityUnit(String name, int declarationStart, int nameStart, int end,
                      boolean reactComponent, boolean lookupSwitch, Map<String, Integer> branches) {
}
