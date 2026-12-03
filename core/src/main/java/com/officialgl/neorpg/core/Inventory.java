package com.officialgl.neorpg.core;

import java.util.ArrayList;
import java.util.List;

/** A fixed row of slots. Used for players and chests. */
public final class Inventory {
    public static final int PLAYER_SLOTS = 30;
    public static final int HOTBAR = 10;
    public static final int CHEST_SLOTS = 20;

    private final Item.Stack[] slots;

    public Inventory(int size) {
        slots = new Item.Stack[size];
    }

    /** The four tools every player starts with. */
    public void addStarterKit() {
        add(Item.PICKAXE, 1);
        add(Item.SWORD, 1);
        add(Item.AXE, 1);
        add(Item.SHOVEL, 1);
    }

    public int size() {
        return slots.length;
    }

    /** @return the stack in a slot, or null if it is empty or does not exist */
    public Item.Stack get(int slot) {
        return slot >= 0 && slot < slots.length ? slots[slot] : null;
    }

    public void set(int slot, Item.Stack stack) {
        slots[slot] = stack == null || stack.count() <= 0 ? null : stack;
    }

    public boolean isEmpty() {
        for (Item.Stack stack : slots) {
            if (stack != null) {
                return false;
            }
        }
        return true;
    }

    public int count(Item item) {
        int total = 0;
        for (Item.Stack stack : slots) {
            if (stack != null && stack.item() == item) {
                total += stack.count();
            }
        }
        return total;
    }

    public Inventory copy() {
        Inventory copy = new Inventory(slots.length);
        System.arraycopy(slots, 0, copy.slots, 0, slots.length);
        return copy;
    }

    public void copyFrom(Inventory other) {
        System.arraycopy(other.slots, 0, slots, 0, slots.length);
    }

    /** Adds everything or nothing. */
    public boolean add(Item item, int count) {
        Inventory result = copy();
        if (result.fill(item, count) > 0) {
            return false;
        }
        copyFrom(result);
        return true;
    }

    /** Tops up existing stacks, then empty slots. @return how many did not fit */
    private int fill(Item item, int count) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < slots.length && count > 0; i++) {
                int have = slots[i] == null ? 0 : slots[i].count();
                boolean usable = pass == 0 ? slots[i] != null && slots[i].item() == item : slots[i] == null;
                int moved = usable ? Math.min(count, item.maxStack() - have) : 0;
                if (moved > 0) {
                    slots[i] = new Item.Stack(item, have + moved);
                    count -= moved;
                }
            }
        }
        return count;
    }

    /** Removes everything or nothing. */
    public boolean remove(Item item, int count) {
        if (count(item) < count) {
            return false;
        }
        for (int i = slots.length - 1; i >= 0 && count > 0; i--) {
            if (slots[i] != null && slots[i].item() == item) {
                int taken = Math.min(count, slots[i].count());
                set(i, new Item.Stack(item, slots[i].count() - taken));
                count -= taken;
            }
        }
        return true;
    }

    public void takeOne(int slot) {
        Item.Stack stack = slots[slot];
        set(slot, new Item.Stack(stack.item(), stack.count() - 1));
    }

    /** Drags one slot onto another: merges equal items, otherwise swaps. */
    public static void move(Inventory from, int fromSlot, Inventory to, int toSlot) {
        Item.Stack source = from.get(fromSlot);
        if (source == null || toSlot < 0 || toSlot >= to.size() || from == to && fromSlot == toSlot) {
            return;
        }
        Item.Stack target = to.get(toSlot);
        if (target != null && target.item() == source.item()) {
            int moved = Math.min(source.count(), source.item().maxStack() - target.count());
            if (moved > 0) {
                to.set(toSlot, new Item.Stack(target.item(), target.count() + moved));
                from.set(fromSlot, new Item.Stack(source.item(), source.count() - moved));
                return;
            }
        }
        to.set(toSlot, source);
        from.set(fromSlot, target);
    }

    /** Sends as much of a slot as fits into another inventory. */
    public static void transfer(Inventory from, int fromSlot, Inventory to) {
        Item.Stack source = from.get(fromSlot);
        if (source != null) {
            int left = to.fill(source.item(), source.count());
            from.set(fromSlot, new Item.Stack(source.item(), left));
        }
    }

    /** Item ids per slot ("" when empty), for messages. */
    public List<String> ids() {
        List<String> ids = new ArrayList<>(slots.length);
        for (Item.Stack stack : slots) {
            ids.add(stack == null ? "" : stack.item().id);
        }
        return List.copyOf(ids);
    }

    public List<Integer> counts() {
        List<Integer> counts = new ArrayList<>(slots.length);
        for (Item.Stack stack : slots) {
            counts.add(stack == null ? 0 : stack.count());
        }
        return List.copyOf(counts);
    }

    public static Inventory of(List<String> ids, List<Integer> counts) {
        Inventory inventory = new Inventory(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            if (!ids.get(i).isEmpty()) {
                inventory.set(i, new Item.Stack(Item.byId(ids.get(i)), counts.get(i)));
            }
        }
        return inventory;
    }
}
