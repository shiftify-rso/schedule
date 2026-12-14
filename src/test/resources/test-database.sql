-- Runs as the container's superuser before the service starts, like the users from charts/service-db.
CREATE ROLE schedule LOGIN PASSWORD 'schedule';
ALTER DATABASE schedule OWNER TO schedule;
