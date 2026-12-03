# Лабораторна робота 5 — Оптимізатор каталогу товарів

Проєкт до дисципліни «Технології розробки на платформі Java»: двостороння взаємодія Java 25 та Kotlin. Java надає незмінні records і блокуючий репозиторій, Kotlin паралельно отримує ціни через корутини на віртуальних потоках, а Java-клієнт викликає Kotlin через `CompletableFuture`.

## Варіант

Номер залікової книжки **N = 4115** взято з попередніх лабораторних робіт у цій папці.

```text
V = N mod 3 = 4115 mod 3 = 2
```

Варіант 2 — «Оптимізатор динамічного каталогу та цінових стратегій».

## Середовище та запуск

Потрібен **JDK 25**. Gradle Wrapper **9.7.0** входить до проєкту та перевіряє SHA-256 дистрибутива. Перший запуск потребує інтернету для залежностей. Версії зафіксовано в `gradle/libs.versions.toml`: Kotlin **2.4.21**, Coroutines **1.10.2**, JSpecify **1.0.0**, JUnit **5.13.4**.

Виконуйте команди з папки цього проєкту.

Windows PowerShell:

```powershell
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain clean build
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain run
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain test
```

Linux або macOS:

```sh
chmod +x gradlew
./gradlew clean build
./gradlew run
./gradlew test
```

`build` компілює обидві мови, запускає JUnit, перевіряє major version усіх основних `.class` і створює ZIP/TAR дистрибутив із залежностями. Розпакуйте `build/distributions/lab5-product-catalog-1.0.0.zip` і з розпакованої папки виконайте `java -cp "lib/*" ua.kpi.comsys.java.HybridApp`. На Linux або macOS також доступний `bin/lab5-product-catalog`. Звичайний JAR у `build/libs` містить код проєкту, а залежності входять до дистрибутива.

## Контракти даних

Пакет `ua.kpi.comsys.polyglot.java` позначено `@NullMarked`.

```java
public record ProductBatchQuery(List<Long> productIds, String categoryFilter) { }
public record PricingSummary(int processedCount, BigDecimal totalCatalogValue,
                             List<String> categories) { }
public @Nullable BigDecimal findBasePrice(long productId)
```

Компактні конструктори records відхиляють `null` у полях і списках. `PricingSummary` також відхиляє від’ємну кількість та суму. `List.copyOf` робить захисні копії списків; зовнішня зміна початкового списку не змінює record. Порожній список товарів допустимий. Повторний ID враховується повторно.

`JavaProductRepository` зберігає незмінний каталог і на кожний виклик імітує I/O затримкою **150–250 мс**, включно з невідомими ID:

| ID | Ціна |
| --- | ---: |
| 1 | 1299.90 |
| 2 | 2499.00 |
| 3 | 799.50 |
| 4 | 159.99 |
| 5 | 349.00 |

Невідомий ID повертає `null`. Kotlin замінює його ціною `defaultPrice`; типове значення — `BigDecimal.TEN`. Резервна ціна має бути невід’ємною, нуль дозволений. Обчислення використовують `BigDecimal` без проміжного `double` та без округлення.

Відповідно до алгоритму завдання `categoryFilter` записується до `categories`; репозиторій не містить категорій товарів, тому відбору за категоріями немає. Java-фасад, який не має аргументу категорії, використовує `"ALL"`.

## Паралельна обробка та життєвий цикл

`ProductCatalogOptimizer` створює dispatcher через:

```kotlin
Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
```

`calculateBatchValue(query, defaultPrice)` реєструє задачу в scope сервісу. Ядро `processBatch` виконує `coroutineScope`, `async(loomDispatcher)` для кожного ID та `awaitAll()`. `runInterruptible` дозволяє перервати блокуючий виклик Java при скасуванні. Сума обчислюється після отримання всіх цін.

`SupervisorJob` ізолює незалежні пакети: збій одного пакета скасовує його дочірні запити, але дозволяє обробити наступний пакет. Скасування Java future або Kotlin caller перериває відповідний I/O. `close()` скасовує активні пакети обох API та закриває dispatcher; повторний `close()` допустимий, нові запити після закриття відхиляються.

## Java-friendly ABI

Метод екземпляра зберігає сигнатуру завдання. `@JvmOverloads` генерує overload без `defaultPrice`, `@Throws` додає `throws IllegalArgumentException` у Java ABI. Цей виняток є **unchecked**, хоча в умові його помилково названо checked.

```java
var repo = new JavaProductRepository();
System.out.println(RepositoryExtensionsKt.storeHeader(repo));
try (var service = new ProductCatalogOptimizer(repo)) {
    CompletableFuture<PricingSummary> future =
            service.calculateBatchValueAsync(List.of(1L, 2L, 3L, 999L));
    System.out.println(future.join());
}
```

Додатковий companion-фасад має `@JvmStatic`, `@JvmOverloads`, `@Throws`. Він приймає репозиторій, володіє одноразовим сервісом і закриває його після завершення, помилки або скасування:

```java
var result = ProductCatalogOptimizer.calculateBatchValueAsync(repo, List.of(999L)).join();
```

`@file:JvmName("RepositoryExtensionsKt")` фіксує ім’я класу зі статичним методом extension-функції `storeHeader`. Java-клієнт `ua.kpi.comsys.java.HybridApp` демонструє обидва фасади, overload із типовим значенням, власну резервну ціну та валідацію.

## Результат демонстрації

Для `[1, 2, 3, 999]`:

```text
Extension Result: << STORE: KPI-COMSYS-MAIN >>
Processed result: PricingSummary[processedCount=4, totalCatalogValue=4608.40, categories=[ALL]]
Custom fallback: PricingSummary[processedCount=4, totalCatalogValue=4623.40, categories=[ALL]]
Static facade: PricingSummary[processedCount=1, totalCatalogValue=10, categories=[ALL]]
Validation: Default price must be nonnegative
```

Розрахунок типової суми: `1299.90 + 2499.00 + 799.50 + 10 = 4608.40`. За резервної ціни `25.00` сума становить `4623.40`. Надрукований час залежить від запуску JVM і планування; демонстрація не є бенчмарком.

## Перевірки

JUnit перевіряє дані, точність сум, порожні пакети, повтори ID, відсутні ціни, Kotlin suspend API, Java overload/static ABI, помилки й скасування. Паралельність підтверджується бар’єром `CountDownLatch`: усі чотири запити мають одночасно початися до дозволу завершення. Для кожного worker перевіряється `Thread.isVirtual()`. Це не залежить від порога швидкодії.

Фінальна перевірка 1 грудня 2026 року на Oracle JDK 25.0.1: **21 тест пройдено**, помилок і пропусків немає; `clean build run` успішний. Усі **13** основних `.class` мають major version **69**. Негативна компіляція без fallback очікувано відхилена.

HTML-звіт тестів: `build/reports/tests/test/index.html`. XML: `build/test-results/test/`.

`verifyBytecode`, включений у `build`, перевіряє **major version 69** усіх Java та Kotlin `.class`. Додатково перевірте ABI через JDK `javap`:

```powershell
java -cp gradle/wrapper/gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain verifyBytecode
javap -v build/classes/kotlin/main/ua/kpi/comsys/polyglot/kotlin/ProductCatalogOptimizer.class | Select-String 'major version'
javap -classpath 'build/classes/kotlin/main;build/classes/java/main' -public ua.kpi.comsys.polyglot.kotlin.ProductCatalogOptimizer
```

Негативна перевірка Null-Safety для Windows:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/verify-null-safety.ps1
```

Скрипт створює ізольовану копію під `build/`, видаляє лише `?: defaultPrice` й очікує відмову `compileKotlin` через `BigDecimal?` замість `BigDecimal`. Задано `-Xjspecify-annotations=strict`, а `prices` має явний тип `List<BigDecimal>`. Джерела проєкту зберігаються. Код завершення самого скрипта — `0`, якщо компілятор відмовив з очікуваною діагностикою.

Збережені результати запуску від 1 грудня 2026 року:

- `results/build-demo.txt` — збірка, тести та Java-демонстрація;
- `results/javap.txt` — перевірка major version через `javap -v`;
- `results/abi.txt` — згенеровані Java-сигнатури;
- `results/null-safety-check.txt` — очікувана помилка негативної компіляції;
- `results/test-results/` — копії XML фінального запуску JUnit;
- `report/` — оформлений звіт Word.

## Структура

```text
lab5-product-catalog/
  build.gradle.kts
  settings.gradle.kts
  gradlew
  gradle/libs.versions.toml
  gradle/wrapper/
  src/main/java/ua/kpi/comsys/polyglot/java/    records, repository, package-info
  src/main/kotlin/ua/kpi/comsys/polyglot/kotlin/ service, extensions
  src/main/java/ua/kpi/comsys/java/HybridApp.java
  src/test/java/ua/kpi/comsys/polyglot/
  src/test/kotlin/ua/kpi/comsys/polyglot/
  scripts/verify-null-safety.ps1
  results/
  report/
```

## Подання роботи

Публічний репозиторій роботи: [L3nsss/lab5-product-catalog](https://github.com/L3nsss/lab5-product-catalog).

Репозиторій містить код Java/Kotlin, тести, Gradle Wrapper, результати перевірок і [звіт Word](report/Звіт%20Лабораторна%20робота%205%20Варіант%202.docx). Для здачі прикріпіть посилання на репозиторій у Classroom. Каталоги `build/`, `.gradle/` і `.kotlin/` виключено з Git.

## Документація

- [Kotlin: nullability Java і JSpecify](https://kotlinlang.org/docs/java-interop.html#jspecify-support).
- [Kotlin: виклик із Java та ABI-анотації](https://kotlinlang.org/docs/java-to-kotlin-interop.html).
- [Kotlin: конфігурація Gradle і JVM toolchain](https://kotlinlang.org/docs/gradle-configure-project.html).
- [Kotlin Coroutines API](https://kotlinlang.org/api/kotlinx.coroutines/).
- [Oracle Java 25: Virtual Threads](https://docs.oracle.com/en/java/javase/25/core/virtual-threads.html).
