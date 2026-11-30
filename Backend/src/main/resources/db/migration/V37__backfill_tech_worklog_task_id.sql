-- V37: Tự động ánh xạ ngược task_id cho các bản ghi worklog đã ghi trước V36 (task_id IS NULL)
-- Chỉ gán khi kỹ sư có duy nhất 1 Task đã bắt đầu (IN_PROGRESS / IN_REVIEW / DONE) trong đúng Milestone đó để đảm bảo chính xác tuyệt đối
UPDATE tech_worklogs w
JOIN (
    SELECT milestone_id, assignee_id, MIN(id) AS matched_task_id
    FROM tech_milestone_tasks
    WHERE assignee_id IS NOT NULL
      AND status <> 'TODO'
    GROUP BY milestone_id, assignee_id
    HAVING COUNT(*) = 1
) t ON t.milestone_id = w.milestone_id AND t.assignee_id = w.user_id
SET w.task_id = t.matched_task_id
WHERE w.task_id IS NULL
  AND w.milestone_id IS NOT NULL;
