-- Only schedule may connect to this database on the shared server (infra README → Service database).
REVOKE CONNECT ON DATABASE schedule FROM PUBLIC;
