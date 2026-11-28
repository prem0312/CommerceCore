\getenv app_password DB_PASSWORD
CREATE ROLE commercecore_app LOGIN PASSWORD :'app_password';
ALTER DATABASE commercecore OWNER TO commercecore_app;
