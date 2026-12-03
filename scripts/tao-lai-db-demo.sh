#!/usr/bin/env bash
# Tao lai DB dev voi du lieu demo (DemoDataSeeder), giu cac tai khoan @gmail.com va tai khoan test test.*@hotel.com (mat khau Test@123).
# Truoc khi chay: tat app IntelliJ (8080); sao luu DB:  mysqldump -uroot beach_hotel > ../backup-db/<ten>.sql
# Buoc 1 tu luu tai khoan gmail vao beach_hotel_keep.users (neu DB cu con), 2 xoa + tao DB, 3 dung schema (app khong demo),
# 4 chep lai tai khoan gmail, 5 chay app voi DEMO_DATA=true (~7 phut). Chay: bash scripts/tao-lai-db-demo.sh
set -e
M=/c/xampp/mysql/bin/mysql.exe
MVN="/c/Users/Dell/.m2/wrapper/dists/apache-maven-3.9.16-bin/5grr65jo27hi51sujmtcldfovl/apache-maven-3.9.16/bin/mvn.cmd"
cd /d/CongNgheJava/beach-hotel
if $M -uroot -e "use beach_hotel; select 1 from users limit 1" >/dev/null 2>&1; then
  $M -uroot -e "CREATE DATABASE IF NOT EXISTS beach_hotel_keep; DROP TABLE IF EXISTS beach_hotel_keep.users;
    CREATE TABLE beach_hotel_keep.users AS SELECT * FROM beach_hotel.users WHERE email LIKE '%@gmail.com' OR email LIKE 'test.%@hotel.com';"
fi
$M -uroot -e "DROP DATABASE IF EXISTS beach_hotel; CREATE DATABASE beach_hotel CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;"
boot() { # $1 = DEMO_DATA, $2 = dong log cho biet xong
  DEMO_DATA=$1 "$MVN" -o -q spring-boot:run "-Dspring-boot.run.arguments=--server.port=8082" > target/app8082.log 2>&1 &
  until grep -qE "$2|APPLICATION FAILED|BUILD FAILURE" target/app8082.log 2>/dev/null; do sleep 5; done
}
stop() { for p in $(netstat -ano | grep -E ":8082 .*LISTEN" | awk '{print $5}' | sort -u); do taskkill //F //T //PID $p >/dev/null; done; sleep 3; }
boot false "Started .* in"; stop
cols=$($M -uroot -N -e "select group_concat(concat('\`',column_name,'\`') order by ordinal_position) from information_schema.columns where table_schema='beach_hotel' and table_name='users' and column_name<>'id' and column_name in (select column_name from information_schema.columns where table_schema='beach_hotel_keep' and table_name='users')")
$M -uroot -e "INSERT INTO beach_hotel.users ($cols) SELECT $cols FROM beach_hotel_keep.users ORDER BY id;"
boot true "tuong tac danh gia"
stop
echo "RESEED DONE"
$M -uroot -e "select id,email,role from beach_hotel.users where email like '%@gmail.com'"
