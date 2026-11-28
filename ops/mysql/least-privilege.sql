REVOKE ALL PRIVILEGES ON `commercecore\_db`.* FROM 'commercecore_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON `commercecore\_db`.* TO 'commercecore_app'@'%';
