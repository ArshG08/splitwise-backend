-- Apply once to an existing MySQL database before deploying the category field.
ALTER TABLE expenses
    ADD COLUMN category ENUM(
        'FOOD', 'TRANSPORT', 'SHOPPING', 'ACCOMMODATION', 'ENTERTAINMENT',
        'UTILITIES', 'HEALTHCARE', 'EDUCATION', 'OTHER'
    ) NOT NULL DEFAULT 'OTHER';
