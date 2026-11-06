#!/bin/bash
# Khoi dong SQL Server, tao database VietGoDB + tai khoan vietgo_app,
# roi chay ung dung. Neu SQL Server khong len duoc thi dung H2 de web van mo.

/opt/mssql/bin/sqlservr > /tmp/sqlserver.log 2>&1 &

if [ -x /opt/mssql-tools18/bin/sqlcmd ]; then
  SQLCMD="/opt/mssql-tools18/bin/sqlcmd -C"
else
  SQLCMD="/opt/mssql-tools/bin/sqlcmd"
fi

echo ">>> Dang khoi dong SQL Server..."
ready=0
for i in $(seq 1 120); do
  if $SQLCMD -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -Q "SELECT 1" > /dev/null 2>&1; then
    ready=1
    break
  fi
  sleep 1
done

if [ "$ready" = "1" ] && $SQLCMD -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -b -i /app/01_create_database.sql; then
  echo ">>> SQL Server san sang - chay VietGo voi SQL Server"
  exec java -jar /app/app.jar
fi

echo ">>> SQL Server KHONG khoi dong duoc - chay VietGo voi H2. Log SQL Server:"
tail -n 40 /tmp/sqlserver.log
exec java -Dspring.profiles.active=h2 -jar /app/app.jar
