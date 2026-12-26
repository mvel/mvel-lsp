package org.mvel3.domain;

import java.util.ArrayList;
import java.util.List;

public class Hospital {

    private List<Ward> wards = new ArrayList<>();

    public List<Ward> getWards() {
        return wards;
    }
}
