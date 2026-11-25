# Лабораторная работа 4 - Java Message Service

В каталоге библиотеки из третьей работы есть авторы и книги. Изменение через форму или REST попадает в журнал. Если при добавлении или редактировании книги на складе осталось меньше трех экземпляров, библиотекарь получает письмо.

## Как проходит изменение

1. `LibraryService` сохраняет автора или книгу и вызывает `ChangePublisher` в той же транзакции. При удалении сервис заранее сохраняет значения полей.
2. `ChangePublisher` отправляет постоянное сообщение `TextMessage` в тему `LibraryChanges`. Тема нужна, чтобы оба обработчика независимо получили одно и то же событие. Для каждого настроена отдельная долговременная подписка.
3. Текст сообщения - JSON. В нем передаются версия формата, уникальный UUID события, время, операция, тип и ID сущности. Поля `data.before` и `data.after` содержат значения до и после изменения. При добавлении `before` равен `null`, при удалении `after` равен `null`.
4. Первый MDB, `AuditListener`, проверяет тип JMS-сообщения и разбирает его через `ChangeEvent.decode`. Для корректного события он записывает строку в `audit_log`. По UUID можно отличить повторную доставку события. Журнал сохраняет снимки даже после удаления книги или автора.
5. Второй MDB, `NotificationListener`, проверяет тот же формат. Он отправляет письмо для операций `INSERT` и `UPDATE` над книгой, если новый остаток равен 0, 1 или 2. При остатке 3 письма уже нет. Если остаток изменился с 2 до 1, это еще одно подходящее событие.
6. Получатели задаются в `mail.properties` через запятую. В письме есть ID книги, UUID события и новые значения полей. После отправки обработчик записывает UUID и адресатов в `notification_log`. Если процесс аварийно завершится между приемом письма SMTP-сервером и фиксацией транзакции БД, возможна повторная отправка.

## Сборка и первый запуск

Нужны JDK 21, Maven, WildFly 39.0.1.Final и Mailpit. Ниже команды для Windows `cmd`. Открывайте окна из каталога `04-jms`. Задайте `JAVA_HOME`, добавьте Java, Maven и Mailpit в `PATH`. В примерах `WILDFLY_HOME` - путь к распакованному WildFly.

**1. Соберите приложение и создайте базу.** Maven запускает тесты и собирает `target/library.war`. SQL-файлы выполняются один раз для новой базы. В первом файле создаются таблицы, во втором добавляются два автора и три книги.

```bat
set "WILDFLY_HOME=C:\tools\wildfly-39.0.1.Final"
mvn clean verify
java -cp "%WILDFLY_HOME%\modules\system\layers\base\com\h2database\h2\main\*" org.h2.tools.RunScript -url jdbc:h2:./data/library -user sa -password practice -script database/schema.sql
java -cp "%WILDFLY_HOME%\modules\system\layers\base\com\h2database\h2\main\*" org.h2.tools.RunScript -url jdbc:h2:./data/library -user sa -password practice -script database/seed.sql
```

**2. Запустите локальную почту** в отдельном окне. Mailpit примет письма для тестового адреса `librarian@library.test`. Файл `mail.properties` задает сервер, порт, отправителя и список получателей.

```bat
mailpit --listen 127.0.0.1:18425 --smtp 127.0.0.1:11425 --database data/mailpit.db
```

**3. Запустите сервер** из окна первого шага. Для первого запуска скопируйте конфигурацию из чистого дистрибутива WildFly. Профиль `standalone-full.xml` включает брокер сообщений и фабрику соединений `java:jboss/DefaultJMSConnectionFactory`.

```bat
mkdir runtime\server\configuration
xcopy "%WILDFLY_HOME%\standalone\configuration\*" runtime\server\configuration\ /I /Y
"%WILDFLY_HOME%\bin\standalone.bat" "-Djboss.server.base.dir=%CD%\runtime\server" -c standalone-full.xml -b=127.0.0.1 -bmanagement=127.0.0.1 -Djboss.socket.binding.port-offset=10400 -P mail.properties
```

**4. Подключитесь к WildFly** из другого окна в каталоге работы. Укажите в нем тот же путь к серверу.

```bat
set "WILDFLY_HOME=C:\tools\wildfly-39.0.1.Final"
"%WILDFLY_HOME%\bin\jboss-cli.bat" --connect --controller=127.0.0.1:20390
```

В открывшейся консоли WildFly выполните команды по очереди. Источник данных XA позволяет включить операции с H2 и JMS в одну транзакцию. Последняя команда показывает обе подписки.

```text
xa-data-source add --name=LibraryDS --jndi-name=java:/jdbc/LibraryDS --driver-name=h2 --xa-datasource-class=org.h2.jdbcx.JdbcDataSource --xa-datasource-properties={"URL"=>"jdbc:h2:./data/library"} --user-name=sa --password=practice
/subsystem=datasources/xa-data-source=LibraryDS:test-connection-in-pool
/subsystem=messaging-activemq/server=default/jms-topic=LibraryChanges:add(entries=["java:/jms/topic/LibraryChanges"])
deploy target/library.war
/subsystem=messaging-activemq/server=default/jms-topic=LibraryChanges:list-all-subscriptions
```

При следующем запуске достаточно запустить Mailpit и выполнить команду `standalone.bat` из того же каталога. WildFly сохранит настройки и развернутое приложение в `runtime/server`. Для обновления сборки выполните в консоли WildFly `deploy target/library.war --force`. Для остановки используйте `shutdown`, а в окне Mailpit нажмите Ctrl+C.

## Что показать при сдаче

1. Откройте [каталог](http://127.0.0.1:18480/library/ui). Добавьте книгу с остатком 3. В [журнале](http://127.0.0.1:18480/library/audit) появится `Book INSERT` с новым ID и начальным остатком.
2. Измените остаток на 2. В записи `UPDATE` сравните `before.stock` и `after.stock`. В [почтовом ящике](http://127.0.0.1:18425/) откройте письмо с ID этой книги в теме. Сверьте UUID в письме и журнале.
3. Удалите книгу. В журнале останется запись `DELETE` с последним состоянием. Письма об удалении не будет. Изменения автора также попадают только в журнал.
4. Те же действия доступны через REST. Списки книг можно открыть как [JSON](http://127.0.0.1:18480/library/api/books), [XML](http://127.0.0.1:18480/library/api/books?format=xml) и [HTML через XSL](http://127.0.0.1:18480/library/view/books).
