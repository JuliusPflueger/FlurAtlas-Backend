# Backend

Java 21, Maven Wrapper, Spring Boot und Flyway. `./mvnw verify` vor Abschluss ausführen. Domänenmodule folgen Controller → UseCase → Repository. Jede private Abfrage ist auf das authentifizierte Konto begrenzt. Testdatenbank und produktive Datenbank getrennt halten. TransferQuiz ausschließlich lesend verwenden.
