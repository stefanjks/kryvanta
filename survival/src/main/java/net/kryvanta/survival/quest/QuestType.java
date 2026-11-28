package net.kryvanta.survival.quest;

/** Что нужно сделать в задании. */
public enum QuestType {
    PLAYTIME("Активная игра", "мин."),
    MINE("Добыча природных блоков", "шт."),
    COLLECT("Сбор добычи с природных блоков", "шт."),
    KILL("Убийство мобов", "шт."),
    FISH("Рыбалка", "шт."),
    WALK("Путешествие", "блоков"),
    HELP_NEWBIE("Помощь новичкам", "раз"),
    EVENT("Участие в событиях", "раз"),
    VOTE("Голосование за сервер", "раз"),
    HARVEST("Сбор урожая", "шт."),
    BREED("Разведение животных", "раз"),
    CRAFT("Крафт", "шт."),
    ENCHANT("Зачарование", "раз"),
    TRADE("Торговля с жителями", "сделок"),
    DUNGEON("Подземелья", "раз"),
    CONTRACT("Контракты", "раз");

    public final String label;
    public final String unit;

    QuestType(String label, String unit) {
        this.label = label;
        this.unit = unit;
    }
}
