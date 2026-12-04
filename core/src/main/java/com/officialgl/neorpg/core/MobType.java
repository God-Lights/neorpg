package com.officialgl.neorpg.core;

import java.util.List;

/** A kind of creature. */
public final class MobType extends Registry.Entry<MobType.Def> {
    /**
     * @param speed tiles per second
     * @param damage 0 for animals that never attack
     * @param minDepth the shallowest layer it appears on (0 is the surface)
     * @param texture files textures/mobs/NAME_front.png, _side and _back
     */
    public record Def(int health, float speed, float size, int damage, int minDepth, int maxDepth,
            String texture, List<Drop> drops) {
    }

    static final Registry<MobType, Def> REGISTRY = new Registry<>("mob");

    public static final MobType BOAR = core("boar", 10, 1.7f, 0.8f, 0, 0, 0,
            new Drop("core:raw_meat", 2), new Drop("core:hide", 1));
    public static final MobType SLIME = core("slime", 8, 1.3f, 0.7f, 2, 1, 63, new Drop("core:slime_gel", 2));
    public static final MobType SKELETON = core("skeleton", 16, 2.1f, 0.7f, 3, 3, 63, new Drop("core:bone", 2));

    static {
        REGISTRY.sealCore();
    }

    public final String id;
    // Copied from the definition for quick reading; only the registry writes them.
    public int health;
    public float speed;
    public float size;
    public int damage;
    public List<Item.Stack> drops;

    MobType(String id, Def def) {
        super(def);
        this.id = id;
    }

    private static MobType core(String name, int health, float speed, float size, int damage, int minDepth,
            int maxDepth, Drop... drops) {
        return REGISTRY.add(new MobType("core:" + name,
                new Def(health, speed, size, damage, minDepth, maxDepth, name, List.of(drops))));
    }

    @Override
    String key() {
        return id;
    }

    @Override
    void apply(Def def) {
        health = def.health();
        speed = def.speed();
        size = def.size();
        damage = def.damage();
        drops = def.drops().stream().map(drop -> new Item.Stack(Item.byId(drop.item()), drop.count())).toList();
    }

    public Def def() {
        return def;
    }

    public boolean livesAt(int depth) {
        return depth >= def.minDepth() && depth <= def.maxDepth();
    }

    public boolean hostile() {
        return damage > 0;
    }

    public String shortName() {
        return id.substring(id.indexOf(':') + 1);
    }

    public static MobType[] values() {
        return REGISTRY.list().toArray(MobType[]::new);
    }

    public static MobType byId(String id) {
        return REGISTRY.get(id);
    }

    @Override
    public String toString() {
        return id;
    }
}
