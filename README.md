# Spring WebFlux용 API Rate Limiter

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Spring Boot 4.0.1](https://img.shields.io/badge/Spring%20Boot%204.0.1-528321?style=flat-square&logo=springboot&logoColor=white)
![Spring WebFlux](https://img.shields.io/badge/Spring%20WebFlux-327446?style=flat-square&logo=spring&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=flat-square&logo=gradle&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)

## 📋 프로젝트 개요

API 경로별로 요청 횟수를 제한하는 Spring Boot 라이브러리입니다. 요청이 컨트롤러에 도달하기 전에 필터가 한도를 검사하고 초과한 요청에는 HTTP 429를 반환합니다.

### 🎯 핵심 특징

- **경로별 한도** — API 경로 패턴마다 허용 횟수와 집계 기간을 지정합니다.
- **집계 기준 선택** — IP, 쿠키, 브라우저 식별값, 공통 키 등으로 한도를 공유할 요청을 정합니다.
- **규칙 확장** — 서비스별로 `Factor`를 구현해 필터를 수정하지 않고 집계 기준을 추가합니다.

[제한 정책과 요청 처리](#filter) · [집계 기준](#factor) · [동작 예시](#분당-2회-제한-예시) · [설치](#설치) · [설정](#설정) · [프록시 환경](#프록시-환경-설정) · [Spring MVC 버전](https://github.com/dev-yunseong/api-limit-mvc)

## 🛠 기술 스택

[Gradle 빌드 설정](build.gradle)은 JDK 21과 Spring Boot 4.0.1을 사용합니다. Kotlin 코루틴이 저장소의 `Mono<Boolean>` 결과를 기다린 뒤 허용된 요청을 `WebFilterChain`에 넘깁니다.

<a id="filter"></a>

## ⚙️ 제한 정책 설정과 요청 처리

![설정 파일과 직접 구현한 Factor를 통해 등록한 규칙을 ApiLimitFilter가 검사합니다. 허용한 요청은 다음 필터로 전달하고 한도를 초과하면 HTTP 429를 반환합니다.](docs/request-flow.svg)

Spring Boot가 시작할 때 설정 파일의 규칙과 서비스가 등록한 `LimitRule` 빈을 합쳐 `ApiLimitFilter`에 전달합니다. 요청이 들어오면 필터가 경로에 맞는 규칙별로 키를 구하고 한도를 검사합니다. 적용할 규칙이 없으면 요청을 그대로 전달합니다.

| 구성 요소 | 역할 |
| --- | --- |
| [Spring Boot 자동 설정](src/main/kotlin/dev/yunseong/apilimitwebflux/config/ApiLimitAutoConfiguration.kt) | YAML 규칙과 서비스가 등록한 `LimitRule` 빈을 모아 필터에 전달합니다. |
| [`Factor`](src/main/kotlin/dev/yunseong/apilimitwebflux/domain/Factor.kt) | 요청에서 집계 키를 추출합니다. 키의 형태는 구현체가 결정합니다. |
| [인메모리 저장소](src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt) | 키별로 첫 요청 시각부터 정해진 기간 동안 요청 횟수를 누적합니다. |
| [요청 필터](src/main/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilter.kt) | 요청 경로에 해당하는 규칙을 모두 검사하고 한도 초과 시 `429 Too Many Requests`를 반환합니다. |

기본 저장소는 인스턴스마다 별도로 유지됩니다. 서버가 여러 대라면 동일한 키의 요청도 어느 서버로 전달되는지에 따라 남은 한도가 달라집니다.

<a id="factor"></a>

## 🔑 집계 기준에 따른 한도 공유

`Factor`는 요청에서 집계 키를 만듭니다. 같은 저장소에서 키가 같은 요청은 한도를 공유합니다. 예를 들어 같은 공유기를 쓰는 두 이용자는 공인 IP가 같아도 쿠키 값이 다르면 쿠키 기준으로는 각자 한도를 적용받습니다.

### 기본 제공 기능과 서비스별 구현

| 구현체 | 집계 키 | 제공 방식 |
| --- | --- | --- |
| `IPFactor` | 클라이언트 IP 주소 | MVC와 WebFlux 기본 제공 |
| `CookieFactor` | `api_limit` 쿠키 값 | [MVC 기본 제공](https://github.com/dev-yunseong/api-limit-mvc/blob/ef4a1cd4d09d3ce7871f90d6ef786581d1af60c8/src/main/java/dev/yunseong/apilimitmvc/domain/CookieFactor.java) · [매추리에서 WebFlux용으로 구현](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/factor/CookieFactor.kt#L9-L32) |
| `FingerPrintFactor` | `fingerPrintId` 헤더 값 | [매추리에서 구현](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/factor/FingerPrintFactor.kt#L6-L13) |
| `SingleFactor` | 모든 요청에 같은 값 | [개인 웹사이트에서 구현](https://github.com/dev-yunseong/personal-website/blob/cbb79021befc7d0a60416a21e0b52940e2d702db/src/main/java/dev/yunseong/website/ai/config/SingleFactor.java#L8-L14) |

서비스에 필요한 기준은 `Factor`를 구현한 뒤 `LimitRule` 빈으로 등록합니다.

- **[매추리 · WebFlux](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/ApiLimitConfig.kt#L13-L35)** — 쿠키와 브라우저 식별값에 각각 하루 100회 제한을 설정합니다. 요청은 두 규칙을 모두 통과해야 합니다.
- **[개인 웹사이트 · MVC](https://github.com/dev-yunseong/personal-website/blob/cbb79021befc7d0a60416a21e0b52940e2d702db/src/main/java/dev/yunseong/website/ai/config/ApiLimitConfig.java#L13-L23)** — 공개 채팅 API에 고정 키를 지정해 같은 인스턴스의 모든 이용자가 한도를 공유하도록 설정합니다.

## 🔧 요청 집계 방식

### 분당 2회 제한 예시

같은 키로 0초, 50초, 55초, 61초, 62초에 요청을 보냅니다. **다섯 번째 요청**에서 두 방식의 차이가 드러납니다.

| 요청 시각 | 0초 | 50초 | 55초 | 61초 | 62초 |
| --- | --- | --- | --- | --- | --- |
| MVC · 슬라이딩 윈도우 | 허용 | 허용 | 429 | 허용 | **429** |
| WebFlux · 고정 윈도우 | 허용 | 허용 | 429 | 허용 | **허용** |

- **MVC** — 62초 시점에 50초와 61초의 허용 기록이 남아 있어 한도를 초과합니다.
- **WebFlux** — 61초에 새 집계 기간이 시작돼 62초의 요청은 두 번째로 허용됩니다.

### 기본 저장소 구현

각 요청의 시각을 저장하는 대신 키마다 만료 시각과 카운터를 둡니다. 만료 후 첫 요청이 새 카운터를 만듭니다. 만료 전에는 차단될 요청도 먼저 횟수에 포함합니다.

```kotlin
val apiCount = apiCounts.compute(key) { _, existing ->
    if (existing == null || existing.isExpired()) {
        log.debug("Creating new entry for key '{}'", key)
        ApiCount(duration).apply { getAndIncrement() }
    } else {
        val count = existing.getAndIncrement()
        log.debug("Incrementing count for key '{}' to {}", key, count + 1)
        existing
    }
}!!

val isAllowed = apiCount.count.get() <= limit
```

[카운터 생성과 한도 검사 · InMemoryRateLimitStorage.kt L27–38](https://github.com/dev-yunseong/api-limit-webflux/blob/21ea18f1ffcff9d7e5ce0a6a82e20145768a87cf/src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt#L27-L38)

**경계 조건** — 집계 기간이 바뀌면 직전 요청이 얼마나 최근이었는지와 관계없이 한도가 초기화됩니다. 따라서 기간이 바뀌기 직전과 직후에 요청이 몰릴 수 있습니다.

## ✅ 테스트 전략

[필터 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilterTest.kt)에서는 한도를 넘긴 요청이 다음 필터로 전달되지 않는지, 규칙에 없는 경로는 집계에서 빠지는지 확인합니다. 같은 프록시를 거친 두 이용자의 요청도 보내 헤더 설정에 따라 한도가 분리되는지 비교합니다.

## 🚀 시작하기

### 설치

[GitHub Packages](https://github.com/dev-yunseong/api-limit-webflux/packages)에 게시된 라이브러리입니다. [Maven 저장소](gradle/publish.gradle)를 설정한 뒤 `build.gradle`에 의존성을 추가합니다.

```groovy
dependencies {
    implementation 'dev.yunseong:api-limit-webflux:0.1.0'
}
```

### 설정

`application.yml` 또는 `application.properties`에 요청 제한 규칙을 지정합니다.

- `api-limit.rules`에 아래 항목으로 구성한 규칙을 나열합니다.
  - `path`는 규칙을 적용할 요청 경로 패턴입니다.
  - `limit`은 집계 기간에 허용할 최대 요청 횟수입니다.
  - `duration`은 요청을 집계할 기간입니다. `1s`, `1m`, `1h`처럼 지정합니다.
  - `factor`는 요청을 집계할 키를 정합니다. YAML에서는 `IP`만 지원합니다.
- `api-limit.client-ip-header`는 `factor: IP`로 집계할 때 이용자 주소를 읽을 헤더 이름입니다. 기본값은 비어 있습니다. [프록시 환경 설정](#프록시-환경-설정)을 참고하세요.

#### IP 주소별 분당 100회 제한

`application.yml`에 다음과 같이 설정하면 같은 IP 주소에서 `/api/` 아래의 모든 경로로 보낸 요청을 합산합니다. 한도를 넘으면 서버가 `429 Too Many Requests`로 응답합니다.

```yaml
api-limit:
  rules:
    - path: /api/**
      limit: 100
      duration: 1m
      factor: IP
```

## 💡 프록시 뒤에서 이용자별 한도 유지하기

### 프록시 환경 설정

`factor: IP`는 기본적으로 애플리케이션에 연결한 상대의 주소를 사용합니다. 프록시가 있으면 여러 이용자의 요청이 프록시 IP 하나로 집계되어 **모든 이용자가 한도를 공유할 수 있습니다.**

`server.forward-headers-strategy` 설정과 서버가 신뢰하는 프록시 범위를 확인하세요. Cloudflare처럼 공인 IP 주소를 사용하는 CDN은 신뢰 범위에 포함되지 않을 수 있습니다.

> **헤더를 지정하기 전에 프록시를 우회하는 요청을 차단하세요.** 원본 서버가 프록시 주소 대역에서만 요청을 받도록 제한하거나 터널을 사용하세요. 프록시가 클라이언트가 보낸 헤더를 실제 이용자 주소로 덮어쓰는지도 확인해야 합니다. 원본 서버에 직접 접근할 수 있으면 호출자가 헤더 값을 바꿔 제한을 피할 수 있습니다.

프록시가 이용자 주소를 헤더로 전달한다면 아래와 같이 헤더 이름을 지정합니다.

```yaml
api-limit:
  client-ip-header: CF-Connecting-IP   # nginx 설정에 따라 X-Real-IP 등으로 변경
  rules:
    - path: /api/**
      limit: 100
      duration: 1m
      factor: IP
```

지정한 헤더에 IP 주소가 하나만 있을 때 해당 주소를 사용합니다. 헤더가 없거나 값이 호스트 이름 또는 쉼표로 구분한 주소 목록이면 연결 상대의 주소를 사용합니다.

서비스에서 직접 주소를 판별하려면 `ClientIpResolver` 빈을 등록하세요. 자동 설정은 이 빈이 있으면 기본 구현을 등록하지 않습니다.

```kotlin
@Bean
fun clientIpResolver() = ClientIpResolver { exchange -> /* 이용자 IP 주소를 반환하는 식 */ }
```
