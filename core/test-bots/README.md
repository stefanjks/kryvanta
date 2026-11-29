# Боты-тесты KRYVANTA CORE

Нужны: Node 22, `npm i mineflayer`, тестовый Paper 1.21.11 на порту 25599 (online-mode=false), LuckPerms, EssentialsX, TAB, PlaceholderAPI.
Сервер читает консольные команды из cmd.txt (`tail -f cmd.txt | java -jar paper.jar --nogui > log.txt`).
Группы: lp-test.txt + ../docs/lp-setup.txt. Запуск: `node tests.js`, затем `node phase2.js`.
