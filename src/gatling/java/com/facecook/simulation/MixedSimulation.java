package com.facecook.simulation;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.*;
import io.gatling.javaapi.http.*;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 핵심 기능 4개(콕 목록, 탐색 목록, 콕 보내기, 맞콕)를 섞은 혼합 시나리오. 기능마다 리팩토링 전후를 이 시나리오로 함께 잰다.
 *
 * 흐름은 프론트의 실제 호출을 따른다(facecook-fe 2026-12-01 확인).
 * - 10초마다 콕 목록과 매칭 목록을 부른다(ui/공통/liveBadgesStore.ts:175, LIVE_BADGE_POLL_INTERVAL_MS).
 * - 탐색 탭에 들어가면 탐색 목록과 내 프로필을 부른다(ui/탐색/ExploreScreen.tsx:86). 여기서는 차례로 보낸다.
 * - 콕을 보내면 다음 주기를 기다리지 않고 콕 목록과 매칭 목록을 다시 부른다(liveBadgesStore.ts force()).
 *
 * 비율은 행사 전 k6 혼합 테스트(combined_load_test.js)의 값을 그대로 쓴다: 한 주기에 탐색 30%, 콕 보내기 5%.
 * 콕 보내기 안에서 맞콕과 일반 콕은 반반이다(MUTUAL_SHARE).
 * 실제 사용 비율은 남아 있지 않아(확인 못 함) 실제보다 자주 부르는 쪽으로 잡은 값이다.
 *
 * 주의: 실행 전마다 reset_mixed.sql을 돌린다. 콕은 하루 한도와 (보낸 사람, 받는 사람) 유니크 제약이 있어서
 *       지난 실행의 콕이 남아 있으면 409, 429가 늘고 맞콕 대상이 사라져 조건이 달라진다.
 * 주의: 비교 기준이 되므로 비율, 주기, 시간을 바꾸면 이전에 잰 값과 비교할 수 없다. 바꾸면 전후를 모두 다시 잰다.
 */
public class MixedSimulation extends Simulation {

    private static final String PASSWORD = requirePassword();
    private static final int USERS = Integer.parseInt(System.getenv().getOrDefault("USERS", "100"));
    // 한 사용자가 폴링을 반복하는 시간. 10초 주기라 180초면 약 18바퀴다.
    private static final int DURATION_SECONDS = Integer.parseInt(System.getenv().getOrDefault("DURATION", "180"));

    private static final double EXPLORE_RATE = 0.30;
    private static final double COOK_RATE = 0.05;
    // 콕을 보낼 때 맞콕 대상이 있으면 이 확률로 맞콕, 아니면 일반 콕. 옛 k6에는 맞콕이 따로 없어 새로 정한 값이다.
    // 이유: 맞콕을 늘 먼저 하면 대기 콕 3개를 다 쓰기 전에 실행이 끝나 일반 콕 보내기가 거의 재지지 않았다
    //       (5명 40초 시험 실행에서 콕 보내기 0건, 2026-12-01).
    private static final double MUTUAL_SHARE = 0.5;

    FeederBuilder<String> accounts = csv("accounts.csv").circular();

    HttpProtocolBuilder httpProtocol = http
            .baseUrl(System.getenv().getOrDefault("BASE_URL", "http://localhost:8080"))
            .contentTypeHeader("application/json")
            .acceptHeader("application/json");

    // 409(이미 보냄, 이미 매칭, 이미 거절)와 429(하루 한도, COOK_BUSY)는 정상 업무 응답이라 실패로 세지 않는다.
    private static final List<Integer> COOK_HANDLED = List.of(200, 409, 429);

    ChainBuilder poll = exec(session -> session.remove("pendingSenders"))
            .exec(http("콕 목록")
                    .get("/api/cooks")
                    .check(status().is(200))
                    // 나에게 온 대기 콕의 보낸 사람. 있으면 콕을 보낼 때 맞콕을 먼저 한다. 없으면 저장하지 않는다.
                    .check(jsonPath("$.received[?(@.status == 'pending')].userId").ofLong().findAll().optional()
                            .saveAs("pendingSenders")))
            .exec(http("매칭 목록").get("/api/matches").check(status().is(200)));

    ChainBuilder explore = exec(http("탐색 목록")
                    .get("/api/profiles")
                    .check(status().is(200))
                    // 일반 콕을 보낼 상대 후보. 탐색을 한 번이라도 본 사용자만 일반 콕을 보낸다(프론트도 탐색, 프로필 화면에서 보낸다).
                    .check(jsonPath("$[*].userId").ofLong().findAll().optional().saveAs("profileIds")))
            .exec(http("내 프로필").get("/api/profile").check(status().is(200)));

    ChainBuilder mutualCook = exec(session -> {
                List<Long> senders = session.getList("pendingSenders");
                return session.set("receiverId", senders.get(0));
            })
            .exec(http("맞콕")
                    .post("/api/cooks")
                    .body(StringBody("{\"receiverId\":#{receiverId}}"))
                    .check(status().in(COOK_HANDLED)))
            .exec(poll);

    ChainBuilder normalCook = exec(session -> {
                List<Long> ids = session.getList("profileIds");
                return session.set("receiverId", ids.get(ThreadLocalRandom.current().nextInt(ids.size())));
            })
            .exec(http("콕 보내기")
                    .post("/api/cooks")
                    .body(StringBody("{\"receiverId\":#{receiverId}}"))
                    .check(status().in(COOK_HANDLED)))
            .exec(poll);

    ScenarioBuilder scn = scenario("혼합")
            .feed(accounts)
            .exec(http("로그인")
                    .post("/api/auth/login")
                    .body(StringBody("{\"email\":\"#{email}\",\"password\":\"" + PASSWORD + "\"}"))
                    .check(status().is(200)))
            .exitHereIfFailed()
            .during(Duration.ofSeconds(DURATION_SECONDS)).on(
                    exec(poll)
                            .doIf(session -> chance(EXPLORE_RATE)).then(explore)
                            .doIf(session -> chance(COOK_RATE)).then(
                                    doIfOrElse(session -> session.contains("pendingSenders") && chance(MUTUAL_SHARE))
                                            .then(mutualCook)
                                            .orElse(doIf(session -> session.contains("profileIds")).then(normalCook)))
                            .pause(10)
            );

    {
        setUp(scn.injectOpen(rampUsers(USERS).during(10))).protocols(httpProtocol);
    }

    private static boolean chance(double rate) {
        return ThreadLocalRandom.current().nextDouble() < rate;
    }

    private static String requirePassword() {
        String password = System.getenv("LOADTEST_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("LOADTEST_PASSWORD 환경 변수가 없습니다.");
        }
        return password;
    }
}
