#!/usr/bin/env bash
set -euo pipefail

CONTAINER="restaurant-backend-db-1"
DB_USER="feedback"
DB_NAME="feedback"

echo "=========================================="
echo " KhabarDabar historical demo-data seeder"
echo "=========================================="
echo "Target: LOCAL Docker PostgreSQL"
echo "Branches: 2 new demo branches"
echo "Tables: 12 new demo tables"
echo "Feedback: 600 historical records"
echo

read -r -p "Type SEED to proceed: " CONFIRM

if [[ "$CONFIRM" != "SEED" ]]; then
    echo "Cancelled. No database changes made."
    exit 0
fi

docker exec -i "$CONTAINER" psql \
    -v ON_ERROR_STOP=1 \
    -U "$DB_USER" \
    -d "$DB_NAME" <<'SQL'

BEGIN;

DO $$
DECLARE
    rid uuid;
    restaurant_count integer;
    existing_branch uuid;
BEGIN
    SELECT COUNT(*), (ARRAY_AGG(id))[1]
    INTO restaurant_count, rid
    FROM restaurants
    WHERE name = 'KhabarDabar';

    IF restaurant_count <> 1 THEN
        RAISE EXCEPTION
            'Expected exactly one KhabarDabar restaurant, found %',
            restaurant_count;
    END IF;

    SELECT id INTO existing_branch
    FROM branches
    WHERE id = '0017e7b3-e0eb-42cf-af15-aa5e8c236979'
      AND restaurant_id = rid;

    IF existing_branch IS NULL THEN
        RAISE EXCEPTION 'Expected existing test1 branch was not found';
    END IF;

    RAISE NOTICE 'Target restaurant verified: %', rid;
END $$;

-- Branch mapping: preserve existing branch and add two demo branches.

CREATE TEMP TABLE demo_branch_map (
    branch_no integer PRIMARY KEY,
    branch_id uuid NOT NULL
) ON COMMIT DROP;

INSERT INTO demo_branch_map VALUES
(
    1,
    '0017e7b3-e0eb-42cf-af15-aa5e8c236979'
),
(
    2,
    md5('spiceroute-demo-branch-dhanmondi')::uuid
),
(
    3,
    md5('spiceroute-demo-branch-uttara')::uuid
);

INSERT INTO branches (
    id, restaurant_id, name, address, is_active, created_at
)
SELECT
    branch_id,
    (SELECT id FROM restaurants WHERE name = 'KhabarDabar'),
    branch_name,
    branch_address,
    true,
    TIMESTAMPTZ '2026-06-15 09:00:00+06'
FROM (
    VALUES
    (
        2,
        'Dhanmondi (Demo)',
        'Dhanmondi, Dhaka, Bangladesh'
    ),
    (
        3,
        'Uttara (Demo)',
        'Uttara, Dhaka, Bangladesh'
    )
) AS b(branch_no, branch_name, branch_address)
JOIN demo_branch_map m USING (branch_no)
ON CONFLICT (id) DO NOTHING;

-- Add four clearly labelled demo tables per branch.

CREATE TEMP TABLE demo_table_map (
    branch_no integer NOT NULL,
    table_no integer NOT NULL,
    table_id uuid NOT NULL,
    PRIMARY KEY (branch_no, table_no)
) ON COMMIT DROP;

INSERT INTO demo_table_map
SELECT
    b.branch_no,
    t.table_no,
    md5(
        'spiceroute-demo-table:'
        || b.branch_no || ':' || t.table_no
    )::uuid
FROM demo_branch_map b
CROSS JOIN generate_series(1, 4) AS t(table_no);

INSERT INTO tables (
    id,
    restaurant_id,
    branch_id,
    label,
    qr_token,
    is_active,
    created_at
)
SELECT
    t.table_id,
    (SELECT id FROM restaurants WHERE name = 'KhabarDabar'),
    b.branch_id,
    'Demo Table ' || t.table_no,
    substr(
        md5('spiceroute-demo-qr:' || t.branch_no || ':' || t.table_no),
        1,
        22
    ),
    true,
    TIMESTAMPTZ '2026-06-15 10:00:00+06'
FROM demo_table_map t
JOIN demo_branch_map b USING (branch_no)
ON CONFLICT (id) DO NOTHING;

-- Generate 600 historical feedback records.
-- Each branch receives exactly 200 records.

WITH generated AS (
    SELECT
        n,
        ((n - 1) % 3) + 1 AS branch_no,
        ((n - 1) / 3) + 1 AS local_no
    FROM generate_series(1, 600) AS s(n)
),
assigned AS (
    SELECT
        g.*,
        CASE
            WHEN g.branch_no = 1 THEN
                CASE
                    WHEN g.local_no % 10 < 5 THEN 5
                    WHEN g.local_no % 10 < 8 THEN 4
                    WHEN g.local_no % 10 = 8 THEN 3
                    ELSE 2
                END
            WHEN g.branch_no = 2 THEN
                CASE
                    WHEN g.local_no % 10 < 3 THEN 5
                    WHEN g.local_no % 10 < 7 THEN 4
                    WHEN g.local_no % 10 < 9 THEN 3
                    ELSE 2
                END
            ELSE
                CASE
                    WHEN g.local_no % 10 < 2 THEN 5
                    WHEN g.local_no % 10 < 6 THEN 4
                    WHEN g.local_no % 10 < 9 THEN 3
                    ELSE 1
                END
        END AS rating,
        CASE
            WHEN g.local_no % 3 = 0 THEN 'bn'
            WHEN g.local_no % 3 = 1 THEN 'en'
            ELSE 'banglish'
        END AS language,
        g.local_no % 4 = 0 AS is_anonymous
    FROM generated g
),
comments AS (
    SELECT
        a.*,
        CASE
            WHEN language = 'en' AND rating >= 4 THEN
                (ARRAY[
                    'Food was fresh and delicious. Loved the taste.',
                    'Excellent service and very friendly staff.',
                    'Great portion size for the price.',
                    'The biryani was aromatic and perfectly cooked.',
                    'Clean environment and comfortable seating.',
                    'Really enjoyed the meal. Will visit again.',
                    'Good food quality and quick service.',
                    'The chicken was tender and full of flavour.',
                    'Everything was good. Highly recommended.',
                    'Fresh ingredients and excellent presentation.'
                ])[local_no % 10 + 1]

            WHEN language = 'en' AND rating = 3 THEN
                (ARRAY[
                    'Food was okay but could be better.',
                    'Taste was average. Service was acceptable.',
                    'Good portion but the food was slightly cold.',
                    'Waiting time was longer than expected.',
                    'Not bad, but the experience was ordinary.',
                    'The food needs a little more seasoning.',
                    'Price feels slightly high for the quality.',
                    'Staff were polite but service was slow.',
                    'The ambience was good, food was average.',
                    'Some dishes were nice, others were disappointing.'
                ])[local_no % 10 + 1]

            WHEN language = 'en' THEN
                (ARRAY[
                    'Food arrived cold and the taste was disappointing.',
                    'Very slow service. Had to wait too long.',
                    'The rice was overcooked and lacked flavour.',
                    'The table was not clean when we arrived.',
                    'Portion size was too small for the price.',
                    'Staff were inattentive and unhelpful.',
                    'Chicken was dry and seemed overcooked.',
                    'The food quality was inconsistent.',
                    'Not worth the price. Very disappointed.',
                    'Order was delayed and the food was cold.'
                ])[local_no % 10 + 1]

            WHEN language = 'bn' AND rating >= 4 THEN
                (ARRAY[
                    'খাবার অনেক মজার ছিল। আবার আসব।',
                    'সার্ভিস ভালো ছিল, কর্মীরাও আন্তরিক।',
                    'পরিবেশ পরিষ্কার এবং সুন্দর।',
                    'বিরিয়ানি খুব ভালো লেগেছে।',
                    'দামের তুলনায় খাবারের পরিমাণ ভালো।',
                    'সবকিছু ভালো ছিল, ধন্যবাদ।',
                    'খাবার টাটকা ছিল এবং স্বাদও ভালো।',
                    'পরিবার নিয়ে আসার জন্য ভালো জায়গা।',
                    'খুব ভালো অভিজ্ঞতা হয়েছে।',
                    'পরিবেশন দ্রুত ছিল, খাবারও সুস্বাদু।'
                ])[local_no % 10 + 1]

            WHEN language = 'bn' AND rating = 3 THEN
                (ARRAY[
                    'মোটামুটি ভালো, তবে আরও উন্নতি করা যায়।',
                    'খাবার ঠিক ছিল কিন্তু একটু ঠান্ডা।',
                    'সার্ভিস ভালো, তবে অপেক্ষা করতে হয়েছে।',
                    'স্বাদ আরেকটু ভালো হতে পারত।',
                    'দাম একটু বেশি মনে হয়েছে।',
                    'পরিবেশ ভালো, খাবার মাঝারি মানের।',
                    'খাবারের পরিমাণ আরেকটু বেশি হলে ভালো হতো।',
                    'সব মিলিয়ে অভিজ্ঞতা মোটামুটি।',
                    'কিছু খাবার ভালো ছিল, কিছু তেমন না।',
                    'আরেকটু দ্রুত সার্ভিস আশা করেছিলাম।'
                ])[local_no % 10 + 1]

            WHEN language = 'bn' THEN
                (ARRAY[
                    'খাবার ঠান্ডা ছিল, ভালো লাগেনি।',
                    'অনেক দেরিতে খাবার দিয়েছে।',
                    'টেবিল পরিষ্কার ছিল না।',
                    'দাম অনুযায়ী খাবারের মান ভালো না।',
                    'মাংস শক্ত ছিল এবং স্বাদও ভালো ছিল না।',
                    'সার্ভিস খুব ধীর ছিল।',
                    'খাবারে লবণ বেশি ছিল।',
                    'পরিমাণ অনেক কম ছিল।',
                    'পরিচ্ছন্নতার দিকে নজর দেওয়া দরকার।',
                    'এই দামে আরও ভালো খাবার আশা করেছিলাম।'
                ])[local_no % 10 + 1]

            WHEN rating >= 4 THEN
                (ARRAY[
                    'Khabar onek tasty chilo, abar ashbo.',
                    'Service valo chilo, staff friendly.',
                    'Biryani ta really bhalo chilo.',
                    'Poriman ar quality duita e valo.',
                    'Environment clean and comfortable.',
                    'Overall experience darun chilo.',
                    'Food fresh chilo, taste o excellent.',
                    'Price onujayi quality valo.',
                    'Family niye ashar jonno valo place.',
                    'Definitely abar visit korbo.'
                ])[local_no % 10 + 1]

            WHEN rating = 3 THEN
                (ARRAY[
                    'Motamuti valo, aro improve kora jay.',
                    'Food thik chilo but ektu cold.',
                    'Service okay, but wait korte hoyeche.',
                    'Taste aro better hote parto.',
                    'Price ektu beshi mone hoyeche.',
                    'Overall experience average chilo.',
                    'Portion aro beshi hole valo hoto.',
                    'Kichu item valo, kichu average.',
                    'Service ektu fast hole valo hoto.',
                    'Not bad, but exceptional o na.'
                ])[local_no % 10 + 1]

            ELSE
                (ARRAY[
                    'Food cold chilo, bhalo lage nai.',
                    'Onek late kore food serve korse.',
                    'Table clean chilo na.',
                    'Price onujayi quality valo na.',
                    'Chicken dry chilo and taste kharap.',
                    'Service onek slow chilo.',
                    'Food e salt beshi chilo.',
                    'Portion onek kom chilo.',
                    'Cleanliness improve kora dorkar.',
                    'Ei price e aro valo expect korsilam.'
                ])[local_no % 10 + 1]
        END AS comment
    FROM assigned a
)
INSERT INTO feedbacks (
    id,
    restaurant_id,
    branch_id,
    table_id,
    rating,
    comment,
    customer_name,
    customer_phone,
    is_anonymous,
    language,
    created_at
)
SELECT
    md5('spiceroute-demo-feedback:' || c.n)::uuid,
    (SELECT id FROM restaurants WHERE name = 'KhabarDabar'),
    b.branch_id,
    t.table_id,
    c.rating,
    c.comment,
    CASE
        WHEN c.is_anonymous THEN NULL
        ELSE
            (ARRAY[
                'Rahim Ahmed',
                'Nusrat Jahan',
                'Tanvir Hasan',
                'Sadia Islam',
                'Fahim Rahman',
                'Mim Akter',
                'Sakib Hossain',
                'Nabila Chowdhury',
                'Arif Mahmud',
                'Sumaiya Khan',
                'Imran Kabir',
                'Tanjila Sultana',
                'Rafiul Islam',
                'Farhana Yasmin',
                'Shakil Ahmed',
                'Maliha Noor',
                'Asif Hossain',
                'Anika Rahman',
                'Mehedi Hasan',
                'Tasnim Akter'
            ])[c.local_no % 20 + 1]
    END,
    NULL,
    c.is_anonymous,
    c.language,
    (
        TIMESTAMPTZ '2026-06-15 10:00:00+06'
        + ((c.local_no * 37 + c.branch_no * 13) % 183) * INTERVAL '1 day'
        + ((c.local_no * 7919) % 86400) * INTERVAL '1 second'
    )
FROM comments c
JOIN demo_branch_map b USING (branch_no)
JOIN demo_table_map t
    ON t.branch_no = c.branch_no
   AND t.table_no = ((c.local_no - 1) % 4) + 1
ON CONFLICT (id) DO NOTHING;

COMMIT;

-- Report final results.

SELECT
    r.name AS restaurant,
    COUNT(DISTINCT b.id) AS total_branches,
    COUNT(DISTINCT t.id) AS total_tables,
    COUNT(DISTINCT f.id) AS total_feedback,
    COUNT(f.id) FILTER (
        WHERE f.created_at >= TIMESTAMPTZ '2026-06-15 00:00:00+06'
    ) AS feedback_since_june
FROM restaurants r
LEFT JOIN branches b ON b.restaurant_id = r.id
LEFT JOIN tables t ON t.branch_id = b.id
LEFT JOIN feedbacks f ON f.table_id = t.id
WHERE r.name = 'KhabarDabar'
GROUP BY r.name;

SELECT
    b.name AS branch,
    COUNT(f.id) AS feedback_count,
    ROUND(AVG(f.rating), 2) AS average_rating,
    COUNT(f.id) FILTER (WHERE f.rating <= 2) AS negative_feedback,
    COUNT(f.id) FILTER (WHERE f.rating >= 4) AS positive_feedback
FROM branches b
LEFT JOIN feedbacks f ON f.branch_id = b.id
WHERE b.restaurant_id = (
    SELECT id FROM restaurants WHERE name = 'KhabarDabar'
)
GROUP BY b.id, b.name
ORDER BY b.name;

SQL

echo
echo "Demo data seeding completed."
