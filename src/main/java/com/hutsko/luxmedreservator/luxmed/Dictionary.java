package com.hutsko.luxmedreservator.luxmed;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/** Typed views of the LuxMed dictionaries used by the Telegram bot. */
public final class Dictionary {

    private Dictionary() {
    }

    public record Service(long id, String name, boolean poz) {}

    /** A node of the service tree: a category (has children) or a bookable service (leaf). */
    public record Node(long id, String name, boolean poz, List<Node> children) {
        public boolean leaf() {
            return children.isEmpty();
        }

        public Service asService() {
            return new Service(id, name, poz);
        }

        /** Finds a category (non-leaf) by id anywhere below this node. */
        public java.util.Optional<Node> findCategory(long categoryId) {
            if (!leaf() && id == categoryId) return java.util.Optional.of(this);
            for (Node c : children) {
                var found = c.findCategory(categoryId);
                if (found.isPresent()) return found;
            }
            return java.util.Optional.empty();
        }
    }

    /** The whole service tree under a synthetic root (id -1). */
    public static Node tree(JsonNode groups) {
        return new Node(-1, "All services", false, nodes(groups));
    }

    private static List<Node> nodes(JsonNode array) {
        List<Node> out = new ArrayList<>();
        for (JsonNode n : array) {
            out.add(new Node(n.path("id").asLong(), n.path("name").asString(""), n.path("isPoz").asBoolean(false),
                    nodes(n.path("children"))));
        }
        return out;
    }

    public record Facility(long id, String name) {}

    public record Doctor(long id, String name, List<Long> facilityIds) {}

    public record FacilitiesAndDoctors(List<Facility> facilities, List<Doctor> doctors) {}

    /** Flattens the service tree to the bookable leaves. */
    public static List<Service> services(JsonNode groups) {
        List<Service> out = new ArrayList<>();
        collect(groups, out);
        return out;
    }

    private static void collect(JsonNode node, List<Service> out) {
        if (node.isArray()) {
            node.forEach(n -> collect(n, out));
            return;
        }
        JsonNode children = node.path("children");
        if (children.isArray() && !children.isEmpty()) {
            collect(children, out);
        } else if (node.has("id")) {
            out.add(new Service(node.path("id").asLong(), node.path("name").asString(""), node.path("isPoz").asBoolean(false)));
        }
    }

    public static FacilitiesAndDoctors facilitiesAndDoctors(JsonNode root) {
        List<Facility> facilities = new ArrayList<>();
        for (JsonNode f : root.path("facilities")) {
            facilities.add(new Facility(f.path("id").asLong(), f.path("name").asString("")));
        }
        List<Doctor> doctors = new ArrayList<>();
        for (JsonNode d : root.path("doctors")) {
            List<Long> groups = new ArrayList<>();
            d.path("facilityGroupIds").forEach(g -> groups.add(g.asLong()));
            String name = String.join(" ", d.path("academicTitle").asString(""), capitalize(d.path("firstName").asString("")),
                    capitalize(d.path("lastName").asString(""))).trim().replaceAll("\\s+", " ");
            doctors.add(new Doctor(d.path("id").asLong(), name, groups));
        }
        return new FacilitiesAndDoctors(facilities, doctors);
    }

    /** "AGNIESZKA" -> "Agnieszka", "KOWALSKA-NOWAK" -> "Kowalska-Nowak". */
    static String capitalize(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        boolean up = true;
        for (char c : s.toCharArray()) {
            sb.append(up ? Character.toUpperCase(c) : Character.toLowerCase(c));
            up = !Character.isLetter(c);
        }
        return sb.toString();
    }
}
