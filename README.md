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

![필터가 경로별 규칙을 선택하고 Factor로 키를 추출한 뒤 교체 가능한 RateLimitStorage에서 한도를 검사하는 과정](docs/request-flow.svg)

[Spring Boot 자동 설정](src/main/kotlin/dev/yunseong/apilimitwebflux/config/ApiLimitAutoConfiguration.kt)이 YAML 규칙과 서비스에서 등록한 `LimitRule` 빈을 합칩니다. [필터](src/main/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilter.kt)는 경로에 맞는 규칙 중 하나라도 한도를 넘으면 HTTP 429를 반환하고, 그 외에는 요청을 다음 필터로 넘깁니다.

<a id="factor"></a>

## 🔑 집계 기준

기본 구현체인 [`IPFactor`](src/main/kotlin/dev/yunseong/apilimitwebflux/domain/IPFactor.kt)는 클라이언트 IP 주소로 요청을 집계합니다. YAML에서는 `factor: IP`만 지원합니다.

다른 기준으로 집계하려면 [`Factor`](src/main/kotlin/dev/yunseong/apilimitwebflux/domain/Factor.kt)를 구현해 `LimitRule` 빈에 지정합니다.

### 저장소 교체

기본 [인메모리 저장소](src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt)는 서버 인스턴스별로 한도를 관리합니다. 여러 서버가 한도를 공유하려면 Redis 등 외부 저장소에 연결하는 [`RateLimitStorage<Any>`](src/main/kotlin/dev/yunseong/apilimitwebflux/storage/RateLimitStorage.kt) 구현체를 빈으로 등록합니다.

## 분당 2회 제한 예시

| 요청 시각 | 0초 | 50초 | 55초 | 61초 | 62초 |
| --- | --- | --- | --- | --- | --- |
| 처리 결과 | 허용 | 허용 | 429 | 허용 | **429** |

**슬라이딩 윈도우** 방식으로 최근 1분 동안 허용한 요청만 집계합니다. 62초에는 50초와 61초의 기록이 남아 있어 HTTP 429를 반환합니다.

### 기본 저장소 구현

```kotlin
var allowed = false
storage.compute(window) { k, existing ->
    val timestamps = existing ?: ArrayDeque<Long>()
    val now = nowMillis()
    while (timestamps.isNotEmpty() && now - timestamps.first() > k.durationMillis) {
        timestamps.removeFirst()
    }
    if (timestamps.size < limit) {
        timestamps.addLast(now)
        allowed = true
    }
    timestamps
}
return Mono.just(allowed)
```

같은 키와 집계 기간에 대해 만료 기록 제거와 한도 검사를 한 번에 처리합니다. 정확히 60초 전의 요청은 집계에 포함합니다.

[저장소 구현](https://github.com/dev-yunseong/api-limit-webflux/blob/0ab7160bea520f5445cdb2d63f40c5b6c761c41e/src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt#L25-L38) · [집계 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorageTest.kt) · [저장소 교체 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/config/ApiLimitAutoConfigurationTest.kt) · [필터 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilterTest.kt)

## 🚀 시작하기

### 설치

아래 예시는 `0.2.0` 배포 후 사용할 수 있습니다.

[GitHub Packages](https://github.com/dev-yunseong/api-limit-webflux/packages)의 [Maven 저장소](gradle/publish.gradle)를 설정하고 [build.gradle](build.gradle)에 의존성을 추가합니다.

```groovy
dependencies {
    implementation 'dev.yunseong:api-limit-webflux:0.2.0'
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

`application.yml`에서 `/api/**` 전체에 IP당 분당 100회를 허용합니다.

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
