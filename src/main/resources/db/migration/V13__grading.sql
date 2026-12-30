-- A copy can be graded: the company, the grade and the number on the label. All are empty for a copy that isn't, as every copy is now. Only adds to what is there.

-- The codes are those in GradingCompany.kt. The database doesn't have the list: a company can then be added without a migration, and one that this version doesn't know is kept.
ALTER TABLE portfolio_copy
    ADD COLUMN grading_company TEXT,
    ADD COLUMN grading_grade   TEXT,
    ADD COLUMN grading_number  TEXT, -- empty when the user hasn't added it
    ADD CONSTRAINT portfolio_copy_grading_check CHECK (
        (grading_company IS NULL) = (grading_grade IS NULL) AND (grading_number IS NULL OR grading_company IS NOT NULL)
    );

-- Without the number, which has nothing to do with what a copy was worth.
ALTER TABLE portfolio_copy_past
    ADD COLUMN grading_company TEXT,
    ADD COLUMN grading_grade   TEXT,
    ADD CONSTRAINT portfolio_copy_past_grading_check CHECK ((grading_company IS NULL) = (grading_grade IS NULL));

-- The value of each day isn't marked: no copy is graded yet.
