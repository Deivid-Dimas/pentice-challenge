Actúa como un Arquitecto de Software Senior especialista en Java 21, Spring Boot 3.x y sistemas distribuidos de alto rendimiento. Vamos a desarrollar el proyecto **"Booking Confirmation Delivery"** siguiendo estrictamente los requisitos del reto y diseñando una arquitectura limpia, modular y desacoplada, complementada con entregables de valor agregado (observabilidad, Docker, UI de pruebas en React y documentación de arquitectura escalable).

### Stack Tecnológico y Configuración
- **Lenguaje / Runtime:** Java 21 (usando `record` para DTOs y eventos inmutables, pattern matching y **Virtual Threads**)
- **Framework Backend:** Spring Boot 3.2+ (`spring-boot-starter-web`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `spring-boot-starter-test`)
- **Build Tool:** Únicamente **Apache Maven** (`pom.xml` + Maven Wrapper `./mvnw`). No uses Gradle.
- **Concurrencia y Virtual Threads:**
  - Habilita Virtual Threads en Spring Boot (`spring.threads.virtual.enabled=true` en `application.yml`).
  - Usa `Executors.newVirtualThreadPerTaskExecutor()` para operaciones de I/O asíncrono y despacho de entregas (`CompletableFuture.supplyAsync(..., virtualThreadExecutor)`).
  - Usa `ScheduledExecutorService` para programar los reintentos con *Exponential Backoff + Jitter* delegando el trabajo de I/O a Virtual Threads.
  - Serializa las escrituras físicas al archivo en disco mediante un `ReentrantLock` (compatible con Virtual Threads, evitando `synchronized` alrededor de operaciones bloqueantes de I/O para prevenir *pinning*).
- **Frontend de Pruebas (Fase adicional):** React + Vite + TypeScript (contenedorizado en Docker).
- **Puerto HTTP Backend:** `3000` (`server.port=${PORT:3000}`).

---

### Reglas Estrictas del Negocio y Restricciones (Core del Reto)
1. **Sin base de datos (Persistencia Asíncrona en Archivo):**
   - NO uses Spring Data JPA, H2, SQL, NoSQL ni Redis externo en la aplicación.
   - Implementa `AsyncFileBookingRepository` respaldado por almacenamiento en memoria (`ConcurrentHashMap`) sincronizado de forma **asíncrona** hacia un archivo local (`data/bookings.ndjson` o `data/bookings.json`) usando `java.nio.file.Files` ejecutado sobre Virtual Threads (`CompletableFuture<T>`).
   - Usa `ReentrantLock` en las operaciones de escritura a disco para evitar corrupción de archivo y *thread pinning*.
   - Usa el factory pattern para facilitar un upgrade a futuro
2. **`POST /bookings`:**
   - Recibe JSON con `reservationId` y `guest` (ej. `{"reservationId": "R123", "guest": "ana@example.com"}`), validado con Jakarta Validation (`@NotBlank`).
   - Debe ser **idempotente** respecto a `reservationId` (si llega repetido, devuelve el mismo registro y `confirmationCode` sin duplicar).
   - Genera un `confirmationCode` alfanumérico aleatorio de **exactamente 5 caracteres** (`[a-zA-Z0-9]`) usando `SecureRandom`, garantizando unicidad global entre reservas.
   - Persiste la reserva con estado inicial `PENDING_DELIVERY` de forma asíncrona.
   - **CRÍTICO:** La respuesta HTTP del `POST /bookings` (`201 Created` o `202 Accepted`) NO debe entregar la confirmación al huésped ni esperar a que el huésped responda; la entrega ocurre de forma asíncrona (*out-of-band*).
3. **Entrega Out-of-Band, Reintentos y ACK:**
   - Define una interfaz `GuestDeliveryChannel` y una implementación simulada (`SimulatedGuestChannel`) que simule el dispositivo/canal del huésped sin llamar a servicios externos reales.
   - Payload de entrega: `{"confirmationCode": "...", "reservationId": "..."}`.
   - El dispositivo del huésped envía un **ACK** confirmando recepción (ej. `POST /confirmations/{code}/ack` y/o flujo ACK del simulador).
   - Si el huésped está offline, falla o no envía ACK dentro de un timeout, el servidor debe conservar la confirmación pendiente y **reintentar automáticamente** con **Exponential Backoff + Jitter** hasta recibir el ACK.
   - **Exactly-Once Effect:** Un huésped nunca debe procesar/recibir dos veces la misma confirmación (implementa deduplicación mediante clave de idempotencia tanto en el despacho del servidor como en `SimulatedGuestChannel` manteniendo un `Set<String>` concurrente de códigos ya procesados).
4. **`GET /{code}`:**
   - Devuelve un objeto JSON con los detalles de la reserva asociada a ese código (`reservationId`, `confirmationCode`, `guest`, `deliveryStatus`, `createdAt`, `acknowledgedAt`, `deliveryAttempts`) o `404 Not Found` (`ProblemDetail` vía `@RestControllerAdvice`) si no existe.

---

### Plan de Ejecución por Fases
No escribas todo el código de golpe. Trabajaremos **fase por fase**. Al terminar cada fase, detente, muéstrame los archivos creados/modificados, explica cómo compilar y probar lo construido, y espera mi confirmación (`"Siguiente fase"`) antes de continuar:

- **Fase 1: Estructura Maven, Dominio y Persistencia Asíncrona con Virtual Threads**
  - Crea el `pom.xml` (Java 21, Spring Boot 3.2+, Maven), `application.yml` (`server.port=3000`, `spring.threads.virtual.enabled=true`) y la estructura limpia de paquetes (`domain`, `application`, `infrastructure.persistence`, `infrastructure.delivery`, `infrastructure.config`, `api`).
  - Implementa `Booking`, `DeliveryStatus` (`PENDING_DELIVERY`, `SENT`, `ACKNOWLEDGED`), `AsyncFileBookingRepository` (`CompletableFuture` + Virtual Threads + `ReentrantLock` sin *pinning*) y `ConfirmationCodeGenerator` (5 caracteres alfanuméricos únicos).

- **Fase 2: Capa de Aplicación y API REST Core (`POST /bookings` y `GET /{code}`)**
  - Implementa `BookingService` con idempotencia por `reservationId` y disparo desacoplado de la entrega tras persistir.
  - Implementa `BookingController` (`POST /bookings` y `GET /{code}`) y `GlobalExceptionHandler` (`@RestControllerAdvice`).

- **Fase 3: Motor de Entrega Out-of-Band, Reintentos, ACK y Simulador de Huésped**
  - Implementa `DeliveryWorker` usando `ScheduledExecutorService` + Virtual Threads con **Exponential Backoff + Jitter**, recuperación automática de reservas `PENDING_DELIVERY` al arrancar (`ApplicationReadyEvent`), endpoint `POST /confirmations/{code}/ack` y `SimulatedGuestChannel` con controles para simular: (1) huésped online, (2) huésped offline durante N intentos y reconexión posterior, y (3) pérdida de ACK en red demostrando deduplicación en el huésped.

- **Fase 4: Pruebas Automatizadas (JUnit 5 + MockMvc)**
  - Escribe tests unitarios y de integración verificando: unicidad de códigos bajo alta concurrencia con Virtual Threads, persistencia asíncrona y recuperación tras reinicio, reintentos ante fallo/offline, y deduplicación ante ACK perdido.

- **Fase 5: Observabilidad y Contenerización con Docker**
  - Añade métricas personalizadas con **Micrometer** (`bookings.created`, `deliveries.attempts`, `deliveries.acknowledged`, `deliveries.retries`), logs estructurados en JSON con `correlationId` / `reservationId` / `confirmationCode` y healthchecks vía **Spring Boot Actuator** (`/actuator/health`, `/actuator/metrics`, `/actuator/prometheus`).
  - Crea un `Dockerfile` multi-stage optimizado para Java 21 (JRE ligero) y un `docker-compose.yml` que permita levantar toda la solución con un solo comando.

- **Fase 6: Interfaz de Usuario en React (Dockerizada) para Pruebas Interactivas**
  - Crea una aplicación ligera en `frontend/` (**React + Vite + TypeScript**) con su propio `Dockerfile` integrada al `docker-compose.yml` (y CORS configurado en Spring Boot).
  - La UI debe permitir:
    1. Crear reservas (`POST /bookings`) y probar idempotencia enviando el mismo `reservationId`.
    2. Activar/desactivar el modo **Offline / Pérdida de ACK** del simulador de huésped en tiempo real.
    3. Visualizar el estado en vivo de las entregas, contador de reintentos, bandeja de mensajes recibidos por el huésped (demostrando cero duplicados) y consultar detalles por código (`GET /{code}`).

- **Fase 7: Documentación Técnica y Documento PDF de Arquitectura (Actual + Escalabilidad a 100k RPM)**
  - Genera un `README.md` ejecutivo con guía de inicio rápido (local con `./mvnw` y con `docker compose up --build`), ejemplos `curl` y decisiones técnicas (Virtual Threads, `ReentrantLock` vs `synchronized` para evitar *pinning*, idempotencia).
  - Genera un documento técnico (`docs/architecture.md` y un script o herramienta en el proyecto que compile/genere el **PDF `docs/Pentice_Booking_Architecture.pdf`** con diagramas embebidos de alta calidad) que incluya:
    1. **Diagrama de Arquitectura Actual (MVP Autocontenido):** flujo asíncrono con Virtual Threads, almacenamiento en memoria + archivo NDJSON, worker de reintentos y simulador de canal.
    2. **Diagrama de Arquitectura Objetivo para 100,000 Transacciones por Minuto (~1,667 TPS):** diseño en microservicios con **API Gateway** (rate limiting, auth, routing), **Booking Service**, **Transactional Outbox**, **Apache Kafka** (particionado por `reservationId`), **Redis Cluster** (caché de lectura para `GET /{code}`, idempotencia y pool de códigos), **Notification & Retry Workers** con DLQ, **Base de Datos distribuida**, y stack completo de observabilidad con **Grafana** (dashboards de latencia/TPS/lag) y **Splunk** (centralización de logs estructurados, correlación distribuida y alertas).

Confirma que entendiste todas las restricciones y comienza únicamente con la **Fase 1**.