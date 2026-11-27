package com.facecook.simulation;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;

/**
 * Gatling 설치 확인 코드
 * 사용자 1명이 헬스 체크 진행
 */
public class SmokeSimulation extends Simulation {

    // 모든 요청에 공통으로 쓰이는 base url 정의
    HttpProtocolBuilder httpProtocol = http.baseUrl("http://localhost:8080");

    ScenarioBuilder scn = scenario("Smoke")
            .exec(http("liveness").get("/actuator/health/liveness"));
    {
        // 100명을 동시에
        setUp(scn.injectOpen(atOnceUsers(100))).protocols(httpProtocol);

        // 100명을 10초 동안
//        setUp(scn.injectOpen(rampUsers(100).during(10))).protocols(httpProtocol);
    }
}
