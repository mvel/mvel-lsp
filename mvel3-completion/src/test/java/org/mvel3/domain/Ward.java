package org.mvel3.domain;

import java.util.ArrayList;
import java.util.List;

public class Ward {

    private String name;
    private List<Person> patients = new ArrayList<>();

    public Ward(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }

    public List<Person> getPatients() {
        return patients;
    }
}
