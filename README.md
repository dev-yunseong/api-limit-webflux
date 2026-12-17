# Spring WebFlux용 API Rate Limiter

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Spring Boot 4.0.1](https://img.shields.io/badge/Spring%20Boot%204.0.1-528321?style=flat-square&logo=springboot&logoColor=white)
![Spring WebFlux](https://img.shields.io/badge/Spring%20WebFlux-327446?style=flat-square&logo=spring&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=flat-square&logo=gradle&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)

API 경로별로 요청 횟수를 제한하는 Spring Boot 라이브러리입니다.

[요청 처리](#filter) · [집계 기준](#factor) · [동작 예시](#분당-2회-제한-예시) · [설치](#설치) · [설정](#설정) · [프록시 환경](#프록시-환경-설정) · [Spring MVC 버전](https://github.com/dev-yunseong/api-limit-mvc)

<a id="filter"></a>

## ⚙️ 제한 정책과 요청 처리

![설정 파일과 사용자 정의 규칙을 적용해 요청을 다음 필터로 넘기거나 HTTP 429를 반환하는 과정](docs/request-flow.svg)

[Spring Boot 자동 설정](src/main/kotlin/dev/yunseong/apilimitwebflux/config/ApiLimitAutoConfiguration.kt)이 YAML 규칙과 서비스에서 등록한 `LimitRule` 빈을 합칩니다. [필터](src/main/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilter.kt)는 경로에 맞는 규칙 중 하나라도 한도를 넘으면 HTTP 429를 반환하고, 그 외에는 요청을 다음 필터로 넘깁니다.

<a id="factor"></a>

## 🔑 집계 기준

| 구현체 | 집계 키 | 제공 방식 |
| --- | --- | --- |
| `IPFactor` | 클라이언트 IP 주소 | MVC와 WebFlux 기본 제공 |
| `CookieFactor` | `api_limit` 쿠키 값 | [MVC 기본 제공](https://github.com/dev-yunseong/api-limit-mvc/blob/ef4a1cd4d09d3ce7871f90d6ef786581d1af60c8/src/main/java/dev/yunseong/apilimitmvc/domain/CookieFactor.java) · [매추리에서 WebFlux용으로 구현](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/factor/CookieFactor.kt#L9-L32) |
| `FingerPrintFactor` | `fingerPrintId` 헤더 값 | [매추리에서 구현](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/factor/FingerPrintFactor.kt#L6-L13) |
| `SingleFactor` | 모든 요청에 같은 값 | [개인 웹사이트에서 구현](https://github.com/dev-yunseong/personal-website/blob/cbb79021befc7d0a60416a21e0b52940e2d702db/src/main/java/dev/yunseong/website/ai/config/SingleFactor.java#L8-L14) |

[`Factor`](src/main/kotlin/dev/yunseong/apilimitwebflux/domain/Factor.kt)가 같은 키를 반환하면 요청들이 한도를 공유합니다. 기본 [인메모리 저장소](src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt)는 서버 인스턴스별로 한도를 관리합니다.

- **[매추리 · WebFlux](https://github.com/Apptive-Game-Team/MaechuriMainServer/blob/11826c146c47b4feecbf9a71cb61480a4b0c7992/src/main/kotlin/com/maechuri/mainserver/global/config/ApiLimitConfig.kt#L13-L35)** — 쿠키와 브라우저 식별값에 각각 하루 100회 제한
- **[개인 웹사이트 · MVC](https://github.com/dev-yunseong/personal-website/blob/cbb79021befc7d0a60416a21e0b52940e2d702db/src/main/java/dev/yunseong/website/ai/config/ApiLimitConfig.java#L13-L23)** — 공개 채팅 이용자 모두가 같은 한도 공유

## 분당 2회 제한 예시

| 요청 시각 | 0초 | 50초 | 55초 | 61초 | 62초 |
| --- | --- | --- | --- | --- | --- |
| MVC · 슬라이딩 윈도우 | 허용 | 허용 | 429 | 허용 | **429** |
| WebFlux · 고정 윈도우 | 허용 | 허용 | 429 | 허용 | **허용** |

MVC는 최근 1분 동안 이미 두 번(50초, 61초) 허용했으므로 **62초 요청을 차단**합니다. WebFlux는 61초부터 새로 집계하므로 두 번째 요청을 허용합니다.

### 기본 저장소 구현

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

키별 카운터를 먼저 증가시키므로 차단한 요청도 집계합니다. 기간이 바뀌면 한도가 초기화돼 만료 직전과 직후에 요청이 몰릴 수 있습니다.

[카운터 생성과 한도 검사 · InMemoryRateLimitStorage.kt L27–38](https://github.com/dev-yunseong/api-limit-webflux/blob/21ea18f1ffcff9d7e5ce0a6a82e20145768a87cf/src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt#L27-L38) · [필터 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilterTest.kt)

## 🚀 시작하기

### 설치

[GitHub Packages](https://github.com/dev-yunseong/api-limit-webflux/packages)의 [Maven 저장소](gradle/publish.gradle)를 설정하고 [build.gradle](build.gradle)에 의존성을 추가합니다.

```groovy
dependencies {
    implementation 'dev.yunseong:api-limit-webflux:0.1.0'
}
```

### 설정

```yaml
api-limit:
  rules:
    - path: /api/**
      limit: 100
      duration: 1m
      factor: IP
```

`application.yml`에서 `/api/**` 전체에 IP당 분당 100회를 허용합니다. YAML의 `factor`는 `IP`만 지원합니다.

### 프록시 환경 설정

프록시 IP로 모든 이용자가 한도를 공유한다면 `client-ip-header`에 실제 이용자 IP를 전달하는 헤더를 지정하세요.

> **헤더 위조 방지** — 원본 서버로 직접 접근하지 못하도록 차단하고 프록시가 외부에서 들어온 헤더를 실제 이용자 IP로 덮어쓰도록 설정하세요.

```yaml
api-limit:
  client-ip-header: CF-Connecting-IP   # nginx 설정에 따라 X-Real-IP 등으로 변경
  rules:
    - path: /api/**
      limit: 100
      duration: 1m
      factor: IP
```

헤더 값이 단일 IP 주소일 때만 해당 주소를 사용합니다. 헤더가 없거나 값이 유효하지 않으면 연결 상대의 주소를 사용합니다.

<details>
<summary>이용자 IP 판별 방식 변경</summary>

`ClientIpResolver` 빈을 등록하면 기본 구현을 대체합니다.

```kotlin
@Bean
fun clientIpResolver() = ClientIpResolver { exchange -> /* 이용자 IP 주소를 반환하는 식 */ }
```

</details>
