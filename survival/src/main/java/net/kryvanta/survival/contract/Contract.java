package net.kryvanta.survival.contract;

import org.bukkit.Material;

import java.util.UUID;

public final class Contract {
    public enum Type {
        GATHER("Добыть ресурсы", Material.IRON_PICKAXE, true),
        DELIVER("Доставить предметы", Material.CHEST_MINECART, true),
        FIND("Найти редкий предмет", Material.SPYGLASS, true),
        BUILD("Построить сооружение", Material.BRICKS, false);

        public final String label;
        public final Material icon;
        public final boolean items;

        Type(String label, Material icon, boolean items) {
            this.label = label;
            this.icon = icon;
            this.items = items;
        }
    }

    public enum Status {
        OPEN("Открыт"), ACCEPTED("В работе"), SUBMITTED("Ждёт проверки"), DISPUTED("Спор у администрации"),
        COMPLETED("Выполнен"), CANCELLED("Отменён"), REFUNDED("Возврат заказчику");
        public final String label;
        Status(String label) { this.label = label; }
    }

    public final long id;
    public final UUID creator;
    public final String creatorName;
    public final Type type;
    public final String title;
    public final Material material;
    public final int amount;
    public final long reward;
    public Status status;
    public UUID executor;
    public String executorName;
    public final long created;
    public long accepted, submitted, finished, expires;
    public boolean collected;

    public Contract(long id, UUID creator, String creatorName, Type type, String title, Material material, int amount, long reward,
                    Status status, UUID executor, String executorName, long created, long accepted, long submitted, long finished, long expires, boolean collected) {
        this.id = id;
        this.creator = creator;
        this.creatorName = creatorName;
        this.type = type;
        this.title = title;
        this.material = material;
        this.amount = amount;
        this.reward = reward;
        this.status = status;
        this.executor = executor;
        this.executorName = executorName;
        this.created = created;
        this.accepted = accepted;
        this.submitted = submitted;
        this.finished = finished;
        this.expires = expires;
        this.collected = collected;
    }

    public boolean active() {
        return status == Status.OPEN || status == Status.ACCEPTED || status == Status.SUBMITTED || status == Status.DISPUTED;
    }
}
