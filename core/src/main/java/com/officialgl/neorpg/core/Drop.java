package com.officialgl.neorpg.core;

/** An item id and how many; by id so tiles can be defined before the items they give. */
public record Drop(String item, int count) {
}
