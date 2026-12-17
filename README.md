# Spring WebFlux용 API Rate Limiter

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Spring Boot 4.0.1](https://img.shields.io/badge/Spring%20Boot%204.0.1-528321?style=flat-square&logo=springboot&logoColor=white)
![Spring WebFlux](https://img.shields.io/badge/Spring%20WebFlux-327446?style=flat-square&logo=spring&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=flat-square&logo=gradle&logoColor=white)
![GitHub Actions](https://img.shields.io/badge/GitHub%20Actions-2088FF?style=flat-square&logo=githubactions&logoColor=white)

## 📋 프로젝트 개요

API 경로별로 이용자의 요청 횟수를 제한하는 Spring Boot 라이브러리입니다. Kotlin `WebFilter`가 요청을 검사하므로 각 컨트롤러에 제한 로직을 따로 작성할 필요가 없습니다.

### 🎯 핵심 특징

- **경로별 한도** — API 경로 패턴마다 허용 횟수와 집계 기간을 지정합니다.
- **이용자 식별** — IP 주소를 사용하거나 서비스에서 식별 키를 직접 정의합니다.
- **고정 윈도우** — 첫 요청부터 정해진 기간 동안 집계한 뒤 새로 셉니다.

[배포 구조](#deployment) · [설계](#요청-제한-규칙과-이용자-식별) · [동작 예시](#분당-2회-제한-예시) · [설치](#설치) · [설정](#설정) · [프록시 환경](#프록시-환경-설정) · [Spring MVC 버전](https://github.com/dev-yunseong/api-limit-mvc)

## 🛠 기술 스택

[Gradle 빌드 설정](build.gradle)은 JDK 21과 Spring Boot 4.0.1을 사용합니다. Kotlin 코루틴이 저장소의 `Mono<Boolean>` 결과를 기다린 뒤 허용된 요청을 `WebFilterChain`에 넘깁니다.

## 🏗 시스템 아키텍처

```mermaid
flowchart LR
    A[요청] --> B{경로에 규칙이 있는가?}
    B -->|없음| F[다음 필터]
    B -->|있음| C[Factor로 키 생성]
    C --> D{모든 규칙을 통과했는가?}
    D -->|예| F
    D -->|아니요| E[HTTP 429]
```

<a id="deployment"></a>

## 📦 배포 아키텍처

이 라이브러리는 Maven 패키지로 배포합니다. 사용하는 서비스가 Gradle 의존성으로 추가하면 해당 애플리케이션 안에서 WebFilter가 요청을 검사합니다.

```mermaid
flowchart TB
    A["main 푸시"] --> B["GitHub Actions · JDK 21"]
    B -->|Gradle publish| C["GitHub Packages · api-limit-webflux"]
    C -->|의존성 다운로드| D["서비스 빌드"]
    D --> E["Spring Boot 애플리케이션"]
    E --> F["WebFilter"]
```

[배포 워크플로](.github/workflows/publish.yml)는 `main`에 푸시하면 `./gradlew publish`를 실행합니다. [게시 설정](gradle/publish.gradle)에서 패키지 이름과 Maven 저장소 주소를 확인할 수 있습니다.

**운영 시 주의 사항** — 서비스를 여러 인스턴스로 실행하면 각 인스턴스의 메모리에 요청 카운터이 따로 생깁니다. 한 이용자의 요청이 여러 인스턴스로 분산되면 서비스 전체의 허용 횟수는 인스턴스 한 곳의 설정값을 넘을 수 있습니다.

## 📁 프로젝트 구조

### 요청 제한 규칙과 이용자 식별

서비스마다 이용자를 구분하는 방법이 다릅니다. **식별 키를 만드는 코드와 한도를 검사하는 필터를 분리**해 서비스가 식별 방식을 바꿔도 같은 필터를 쓸 수 있습니다.

| 구성 요소 | 역할 |
| --- | --- |
| [Spring Boot 자동 설정](src/main/kotlin/dev/yunseong/apilimitwebflux/config/ApiLimitAutoConfiguration.kt) | YAML 규칙과 서비스가 등록한 `LimitRule` 빈을 모아 필터에 전달합니다. |
| [`Factor`](src/main/kotlin/dev/yunseong/apilimitwebflux/domain/Factor.kt) | IP 주소로 이용자를 구분합니다. 서비스 고유의 키가 필요하면 이 인터페이스를 구현합니다. |
| [인메모리 저장소](src/main/kotlin/dev/yunseong/apilimitwebflux/storage/InMemoryRateLimitStorage.kt) | 키별로 첫 요청 시각부터 정해진 기간 동안 요청 횟수를 셉니다. |
| [요청 필터](src/main/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilter.kt) | 요청 경로에 해당하는 규칙을 모두 검사하고 한도 초과 시 `429 Too Many Requests`를 반환합니다. |

기본 저장소는 **서버 인스턴스별로** 집계합니다. 같은 인스턴스에서 여러 규칙이 동일한 키를 반환하면 요청 횟수를 공유합니다.

## 🔧 요청 집계 방식

### 첫 요청부터 집계 기간을 고정하는 이유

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

### 분당 2회 제한 예시

한 이용자가 같은 API에 다섯 번 요청했다고 가정합니다. WebFlux는 첫 요청부터 1분이 지나면 다음 요청부터 다시 셉니다.

| 경과 시간 | 0초 | 50초 | 55초 | 61초 | 62초 |
| --- | --- | --- | --- | --- | --- |
| 필터 판단 | 허용 | 허용 | **429** | 허용 | 허용 |

61초에 새 집계 기간이 시작됩니다. 50초에 보낸 요청은 이전 기간에 속하므로 **62초의 요청도 허용합니다.**

## ✅ 테스트 전략

[필터 테스트](src/test/kotlin/dev/yunseong/apilimitwebflux/filter/ApiLimitFilterTest.kt)에서는 한도를 넘긴 요청이 다음 필터로 전달되지 않는지, 규칙에 없는 경로는 집계에서 빠지는지 확인합니다. 같은 프록시를 거친 두 이용자의 요청도 보내 헤더 설정에 따라 한도가 분리되는지 비교합니다.

## 🚀 시작하기

### 설치

`build.gradle`에 의존성을 추가합니다.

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
  - `factor`는 이용자를 구분하는 방식입니다. YAML에서는 `IP`만 지원합니다.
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
