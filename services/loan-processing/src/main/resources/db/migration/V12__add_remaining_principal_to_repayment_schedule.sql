ALTER TABLE repayment_schedule
    ADD COLUMN remaining_principal DECIMAL(15,2);

WITH calculated_balances AS (
    SELECT
        schedule.id,
        GREATEST(
            loan.amount - SUM(schedule.principal_amount) OVER (
                PARTITION BY schedule.loan_id
                ORDER BY schedule.installment_number
                ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW
            ),
            0
        ) AS remaining_principal
    FROM repayment_schedule schedule
    JOIN loans loan ON loan.id = schedule.loan_id
)
UPDATE repayment_schedule schedule
SET remaining_principal = calculated_balances.remaining_principal
FROM calculated_balances
WHERE schedule.id = calculated_balances.id;

ALTER TABLE repayment_schedule
    ALTER COLUMN remaining_principal SET NOT NULL;
