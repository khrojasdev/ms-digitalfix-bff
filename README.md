# ms-digitalfix-bff

**Proyecto:** DigitalFix - Gestion de ordenes de trabajo para una red de 20 empresas de mantenimiento electrico  
**Componente:** BFF / API interna  
**Asignatura:** DSY1107 Desarrollo Cloud Native I - Duoc UC  
**Primera entrega (EP1):** 14 de septiembre de 2026

## Descripcion

Backend for Frontend: valida el token, resuelve empresa y roles, y orquesta a los microservicios de dominio.

## Tecnologias

Spring Boot 3, Spring Security (resource server), RestClient, Spring for Apache Kafka, Server-Sent Events

## Integrantes

| Integrante | GitHub |
|---|---|
| Kevin Rojas | @khrojasdev |
| Christopher Perez | @ChrisPerezV |
| Diego Lopez | @DiegoLopez-f |

## Repositorios del proyecto

- [`digitalfix-frontend`](https://github.com/khrojasdev/digitalfix-frontend) - Frontend
- [`ms-digitalfix-bff`](https://github.com/khrojasdev/ms-digitalfix-bff) - BFF / API interna **(este)**
- [`ms-digitalfix-usuarios`](https://github.com/khrojasdev/ms-digitalfix-usuarios) - Microservicio
- [`ms-digitalfix-catalog`](https://github.com/khrojasdev/ms-digitalfix-catalog) - Microservicio
- [`ms-digitalfix-workorders`](https://github.com/khrojasdev/ms-digitalfix-workorders) - Microservicio
- [`ms-digitalfix-notify`](https://github.com/khrojasdev/ms-digitalfix-notify) - Microservicio
- [`ms-digitalfix-report`](https://github.com/khrojasdev/ms-digitalfix-report) - Microservicio
- [`ms-digitalfix-audit`](https://github.com/khrojasdev/ms-digitalfix-audit) - Microservicio
- [`digitalfix-infra`](https://github.com/khrojasdev/digitalfix-infra) - Infraestructura

## Rutas que agrega esta entrega

| Ruta | Roles | Hacia |
|---|---|---|
| `GET /api/stream/panel` (SSE) | ADMIN, SUPERVISOR, AUDITOR, CLIENTE | Kafka: `digitalfix.ordenes.actividad` y `digitalfix.sla.alertas` |
| `/api/admin/rabbitmq/**` | ADMIN | ms-digitalfix-rabbitadmin (`/queues`, `/exchanges`, `/bindings`) |
| `/api/admin/kafka/**` | ADMIN | ms-digitalfix-kafkaadmin (`/topics`, `/consumer-groups`, `/cluster`) |
| `PUT /api/workorders/{id}/liberacion` | ADMIN, SUPERVISOR, TECNICO | workorders: el tecnico libera la orden con motivo |
| `PUT /api/workorders/{id}/status` | + CLIENTE | solo para cancelar su orden; workorders valida que sea suya y el estado |
| `GET /api/reports/en-vivo`, `GET /api/avisos/sla` | como el resto de `/api/reports` y `/api/avisos` | report y notify |

## Panel en vivo (Kafka + SSE)

`streaming.EventosEnVivoListener` consume los dos topicos y `streaming.CanalEnVivo`
los reparte a las conexiones abiertas:

- Cada instancia del BFF tiene su propio consumer group (`bff-panel-<host>`), asi
  todas reciben todos los eventos (difusion). report y notify, en cambio,
  comparten su grupo para repartirse el trabajo.
- Empieza por lo mas reciente (`auto-offset-reset=latest`); la foto inicial la da
  `GET /api/reports/en-vivo`.
- Cada empresa ve solo lo suyo. ADMIN y SUPERVISOR: actividad y alertas. AUDITOR:
  actividad. CLIENTE: solo sus ordenes, con estado, tecnico y hora (el motivo de
  una liberacion no se le envia).
- El frontend abre el canal con `fetch` y el token en `Authorization`; el token
  nunca va en la URL.
- Latido cada 25 s, conexion de 30 min (el navegador reconecta) y hasta 5
  pestanas por usuario (la sexta recibe 429).

## Tablero

El backlog completo vive en un unico GitHub Project que enlaza los ocho repositorios.
Columnas: Backlog, To Do, In Progress, In Review, Done. Limite de trabajo en curso: 2 tarjetas por persona.

## Como se trabaja aqui

1. Cada tarea del tablero tiene su propia rama, indicada en el cuerpo del issue.
2. `git switch <rama>` - nunca se trabaja directamente sobre `main`.
3. Commits con Conventional Commits: `feat(catalogo): agrega endpoint de servicios`.
4. Pull request hacia `main` con `Closes #<numero del issue>` en la descripcion.
5. Revisa un companero distinto del autor. Recien ahi se hace merge.

Referencias entre repositorios: `khrojasdev/otro-repo#12`.

## Configuracion

Ninguna credencial vive en este repositorio. Todo llega por variables de entorno;
revisa `.env.example` para saber cuales.
