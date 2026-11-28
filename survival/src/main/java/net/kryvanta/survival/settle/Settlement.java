package net.kryvanta.survival.settle;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class Settlement {
    public enum Role {
        OWNER("Глава"), OFFICER("Старейшина"), MEMBER("Житель");
        public final String label;
        Role(String label) { this.label = label; }
    }

    public final int id;
    public String name;
    public String descr;
    public UUID owner;
    public long treasury;
    public long created;
    public int level;
    public long xp;
    public long questsDone;
    public int claims;
    public final Map<UUID, Role> members = new LinkedHashMap<>();
    public final Map<UUID, String> memberNames = new LinkedHashMap<>();

    public Settlement(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public Role role(UUID id) { return members.get(id); }

    public boolean canManage(UUID id) {
        Role r = members.get(id);
        return r == Role.OWNER || r == Role.OFFICER;
    }
}
