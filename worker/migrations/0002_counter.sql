-- Keeps the pull cursor growing after "Delete all server data" (POST /sync/reset): new rows get sequence numbers
-- above every number handed out before, so no client misses them (decision #58).
CREATE TABLE counter (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  floor INTEGER NOT NULL
);
INSERT INTO counter (id, floor) VALUES (1, 0);
