-- 혼합 시나리오(MixedSimulation)를 돌리기 전에 매번 실행한다.
--
-- 이유: 콕은 하루 한도 10개와 (sender_id, receiver_id) 유니크 제약이 있어서, 지난 실행이 남긴 콕이 있으면
--       다음 실행에서 409, 429가 늘고 맞콕 대상도 사라진다. 실행마다 같은 출발점에서 시작해야 전후를 비교할 수 있다.
-- 기준: 로컬 시드(2026-11-27, 테스트 계정 100명 user_id 1000718~1000817, 매칭된 콕 400개)를 남기고
--       그 뒤에 생긴 콕과 매칭만 지운다. 기준 id는 2026-12-01에 확인한 최댓값이다(cook 203208, match_info 24064).
-- 주의: 다른 PC에서 시드를 새로 넣었다면 위 id와 user_id 범위를 그 DB에 맞게 바꿔야 한다.

-- 콕이 매칭을 참조하므로(fk_cook_match) 콕을 먼저 지운다.
DELETE FROM cook WHERE cook_id > 203208;
DELETE FROM message WHERE match_id > 24064;
DELETE FROM match_mission_assignment WHERE match_id > 24064;
DELETE FROM match_info WHERE match_id > 24064;

-- 맞콕 대상: 사용자마다 대기 중인 받은 콕 3개를 깐다. 보낸 사람은 user_id 기준 10, 20, 30칸 뒤 사람(100명 원형)이다.
-- 시드의 매칭은 1~4칸 이웃끼리라 겹치지 않고, 10/20/30칸은 반대 방향(90/80/70칸)과도 겹치지 않는다.
-- 보낸 시각은 어제로 둔다. 오늘로 두면 보낸 사람의 하루 한도를 3개씩 먼저 써 버린다.
INSERT INTO cook (sender_id, receiver_id, status, sent_at)
SELECT 1000718 + MOD(r.user_id - 1000718 + k.k, 100), r.user_id, 'pending', NOW() - INTERVAL 1 DAY
FROM users r
CROSS JOIN (SELECT 10 AS k UNION ALL SELECT 20 UNION ALL SELECT 30) k
WHERE r.user_id BETWEEN 1000718 AND 1000817;

SELECT status, COUNT(*) FROM cook GROUP BY status;
SELECT COUNT(*) AS matches FROM match_info;
