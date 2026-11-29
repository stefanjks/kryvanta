import sqlite3, sys, json
c = sqlite3.connect(sys.argv[1])
for sql in sys.argv[2:]:
    c.execute(sql)
c.commit()
