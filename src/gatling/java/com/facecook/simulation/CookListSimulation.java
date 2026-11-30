package com.facecook.simulation;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;

public class CookListSimulation extends Simulation {

    // 테스트 계정 비밀번호는 코드에 적지 않고 실행할 때 환경 변수로 넘긴다.
    private static final String PASSWORD = requirePassword();

    // 가상 사용자마다 accounts.csv에서 한 줄씩 꺼낸다. 끝에 닿으면 처음부터 다시 쓴다.
    FeederBuilder<String> accounts = csv("accounts.csv").circular();

    HttpProtocolBuilder httpProtocol = http
            // 옛 코드와 새 코드를 번갈아 잴 때 서버 주소를 BASE_URL 환경 변수로 바꾼다. 없으면 로컬 8080.
            .baseUrl(System.getenv().getOrDefault("BASE_URL", "http://localhost:8080"))
            .contentTypeHeader("application/json")
            .acceptHeader("application/json");

    ScenarioBuilder scn = scenario("콕 목록 조회")
            .feed(accounts)
            // #{email}은 Feeder에서 꺼낸 값으로 바뀐다.
            .exec(http("로그인")
                    .post("/api/auth/login")
                    .body(StringBody("{\"email\":\"#{email}\",\"password\":\"" + PASSWORD + "\"}"))
                    .check(status().is(200)))
            .exitHereIfFailed()
            // 로그인 뒤 콕 목록을 1초 간격으로 10번 조회한다.
            .repeat(10).on(
                    exec(http("콕 목록")
                            .get("/api/cooks")
                            .check(status().is(200)))
                            .pause(1)
            );

    // 사용자 수는 실행할 때 USERS 환경 변수로 넘긴다(예: USERS=300). 없으면 기준 측정(100명)과 같은 조건으로 돈다.
    private static final int USERS = Integer.parseInt(System.getenv().getOrDefault("USERS", "100"));

    {
        setUp(scn.injectOpen(rampUsers(USERS).during(10))).protocols(httpProtocol);
    }

    // 환경 변수가 없으면 "null"이 비밀번호로 들어가 전부 401이 나서 시작 전 방.
    private static String requirePassword() {
        String password = System.getenv("LOADTEST_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("LOADTEST_PASSWORD 환경 변수가 없습니다.");
        }
        return password;
    }
}