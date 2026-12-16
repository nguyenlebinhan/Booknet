-- ==============================================================================
-- BOOKNET — production seed equivalent to DevelopmentUserDataInitializer +
-- DevelopmentBookDataInitializer ("local" profile part only).
-- Safe to run multiple times: every INSERT has a WHERE NOT EXISTS condition
-- or uses INSERT IGNORE on a UNIQUE column, so running it again will not
-- create duplicates.
-- Paste this whole block into the "mysql>" prompt opened by
-- deploy/aws-native/scripts/db-shell.sh
-- ==============================================================================

-- ------------------------------------------------------------------------------
-- 1. Admin account (equivalent to DevelopmentUserDataInitializer)
--    email/password taken from BOOKNET_SEED_ADMIN_EMAIL / BOOKNET_SEED_ADMIN_PASSWORD
--    in the local .env file. The BCrypt hash (strength 10) below is pre-computed.
-- ------------------------------------------------------------------------------
INSERT IGNORE INTO users
  (full_name, email, username, password, role, provider, enabled, email_verified,
   auth_version, status, created_at, updated_at)
VALUES
  ('Library Administrator', 'admin@gmail.com', 'admin',
   '$2b$10$aekWgK0jjtTmQoqTBB/Q5eciF0a8LFpFu8fKvO.ULY.c3E7MKisaK',
   'ROLE_ADMIN', 'LOCAL', 1, 1, 0, 'ACTIVE', NOW(), NOW());

INSERT IGNORE INTO users
  (full_name, email, username, password, role, provider, enabled, email_verified,
   auth_version, status, created_at, updated_at)
VALUES
  ('Librarian', 'librarian@gmail.com', 'librarian',
   '$10$G3AXPWYvZoSrKwW8XK.wE.6I9ZGDUKeD8Hz5fpL7cBj7CP5WhBguK',
   'ROLE_LIBRARIAN', 'LOCAL', 1, 1, 0, 'ACTIVE', NOW(), NOW());
-- ------------------------------------------------------------------------------
-- 2. Authors (equivalent to DevelopmentBookDataInitializer)
--    Author names are proper nouns and are kept as-is, not translated.
-- ------------------------------------------------------------------------------
-- image_url: same S3-backed CoverImageStorage as books (AuthorServiceImpl),
-- key prefix 'covers/'. Only set where a matching real photo was found among
-- the already-uploaded files; left NULL where no confident match exists
-- (Nam Cao, Vũ Trọng Phụng, Nguyễn Du, Huyền Chip) rather than guessing.
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Nguyễn Nhật Ánh', '/covers/e93cb336-36f5-48a9-a8ec-c70e0540ebc7.png', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Nguyễn Nhật Ánh');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Tô Hoài', '/covers/ed3b4018-7af8-419c-bb17-6c912b5a2544.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Tô Hoài');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Haruki Murakami', '/covers/9eac559d-891e-4db9-9236-c2b6c310f127.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Haruki Murakami');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'George Orwell', '/covers/f9c16495-ccd3-4181-9fdd-a09d3414f594.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'George Orwell');
-- Public-domain portraits from Wikimedia Commons (File:Portrait_of_Nam_Cao.jpg,
-- PD-anonymous; File:Vu_Trong_Phung.jpg, PD-Vietnam/PD-1923) — not from the
-- local test-upload pool.
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Nam Cao', '/covers/9dc9013c-2486-4834-850d-c8dbde915d7b.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Nam Cao');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Vũ Trọng Phụng', '/covers/e72682bc-c3c5-44b3-ac5a-8b807753b82b.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Vũ Trọng Phụng');
INSERT INTO authors (name, created_at, updated_at)
SELECT 'Nguyễn Du', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Nguyễn Du');
INSERT INTO authors (name, created_at, updated_at)
SELECT 'Huyền Chip', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Huyền Chip');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'F. Scott Fitzgerald', '/covers/718cff63-68de-4416-bda9-59bba5197c70.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'F. Scott Fitzgerald');
INSERT INTO authors (name, image_url, created_at, updated_at)
SELECT 'Fyodor Dostoevsky', '/covers/ae060939-7ef3-4c60-acc3-fb1d7c86a7ce.jpg', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM authors WHERE name = 'Fyodor Dostoevsky');

SET @a1  = (SELECT id FROM authors WHERE name = 'Nguyễn Nhật Ánh');
SET @a2  = (SELECT id FROM authors WHERE name = 'Tô Hoài');
SET @a3  = (SELECT id FROM authors WHERE name = 'Haruki Murakami');
SET @a4  = (SELECT id FROM authors WHERE name = 'George Orwell');
SET @a5  = (SELECT id FROM authors WHERE name = 'Nam Cao');
SET @a6  = (SELECT id FROM authors WHERE name = 'Vũ Trọng Phụng');
SET @a7  = (SELECT id FROM authors WHERE name = 'Nguyễn Du');
SET @a8  = (SELECT id FROM authors WHERE name = 'Huyền Chip');
SET @a9  = (SELECT id FROM authors WHERE name = 'F. Scott Fitzgerald');
SET @a10 = (SELECT id FROM authors WHERE name = 'Fyodor Dostoevsky');

-- ------------------------------------------------------------------------------
-- 3. Publishers
-- ------------------------------------------------------------------------------
INSERT INTO publishers (name, created_at, updated_at)
SELECT 'Tre Publishing House', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM publishers WHERE name = 'Tre Publishing House');
INSERT INTO publishers (name, created_at, updated_at)
SELECT 'Kim Dong Publishing House', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM publishers WHERE name = 'Kim Dong Publishing House');
INSERT INTO publishers (name, created_at, updated_at)
SELECT 'Writers Association Publishing House', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM publishers WHERE name = 'Writers Association Publishing House');
INSERT INTO publishers (name, created_at, updated_at)
SELECT 'Penguin Books', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM publishers WHERE name = 'Penguin Books');
INSERT INTO publishers (name, created_at, updated_at)
SELECT 'Scribner', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM publishers WHERE name = 'Scribner');

SET @p1 = (SELECT id FROM publishers WHERE name = 'Tre Publishing House');
SET @p2 = (SELECT id FROM publishers WHERE name = 'Kim Dong Publishing House');
SET @p3 = (SELECT id FROM publishers WHERE name = 'Writers Association Publishing House');
SET @p4 = (SELECT id FROM publishers WHERE name = 'Penguin Books');
SET @p5 = (SELECT id FROM publishers WHERE name = 'Scribner');

-- ------------------------------------------------------------------------------
-- 4. Categories
-- ------------------------------------------------------------------------------
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Vietnamese Literature', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Vietnamese Literature');
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Foreign Literature', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Foreign Literature');
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Children''s Literature', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Children''s Literature');
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Novel', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Novel');
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Classic Literature', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Classic Literature');
INSERT INTO categories (name, created_at, updated_at)
SELECT 'Travel - Memoir', NOW(), NOW() FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM categories WHERE name = 'Travel - Memoir');

SET @c1 = (SELECT id FROM categories WHERE name = 'Vietnamese Literature');
SET @c2 = (SELECT id FROM categories WHERE name = 'Foreign Literature');
SET @c3 = (SELECT id FROM categories WHERE name = 'Children''s Literature');
SET @c4 = (SELECT id FROM categories WHERE name = 'Novel');
SET @c5 = (SELECT id FROM categories WHERE name = 'Classic Literature');
SET @c6 = (SELECT id FROM categories WHERE name = 'Travel - Memoir');

-- ------------------------------------------------------------------------------
-- 5. Books + author/category join rows + copies
--    (each book keeps the same isbn/description/cover/barcode as
--    DevelopmentBookDataInitializer, with title/description translated)
-- ------------------------------------------------------------------------------

-- Book 1: Yellow Flowers on the Green Grass (Tôi Thấy Hoa Vàng Trên Cỏ Xanh)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00001-1', 'Yellow Flowers on the Green Grass', @p1, 2010, 'en',
       'A tender, moving coming-of-age story set in a village in central Vietnam.',
       '/covers/71bd73a4-3ae8-403c-b196-8c9b9e8bb196.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00001-1');
SET @b1 = (SELECT id FROM books WHERE isbn = '978-604-1-00001-1');
INSERT INTO book_authors (book_id, author_id) SELECT @b1, @a1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b1 AND author_id=@a1);
INSERT INTO book_categories (book_id, category_id) SELECT @b1, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b1 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b1, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b1 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b1,'CP-001-01','Floor 1 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b1,'CP-001-02','Floor 1 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b1,'CP-001-03','Floor 1 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b1,'CP-001-04','Floor 1 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b1,'CP-001-05','Floor 1 - Shelf A','AVAILABLE',NOW(),NOW());

-- Book 2: Dreamy Eyes (Mắt Biếc)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00002-8', 'Dreamy Eyes', @p1, 1990, 'en',
       'The bittersweet love story of Ngạn and Hà Lan — one of Nguyễn Nhật Ánh''s finest novels.',
       '/covers/d8ff90e8-2179-4778-b85a-468e1022c270.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00002-8');
SET @b2 = (SELECT id FROM books WHERE isbn = '978-604-1-00002-8');
INSERT INTO book_authors (book_id, author_id) SELECT @b2, @a1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b2 AND author_id=@a1);
INSERT INTO book_categories (book_id, category_id) SELECT @b2, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b2 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b2, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b2 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b2,'CP-002-01','Floor 1 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b2,'CP-002-02','Floor 1 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b2,'CP-002-03','Floor 1 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b2,'CP-002-04','Floor 1 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b2,'CP-002-05','Floor 1 - Shelf B','AVAILABLE',NOW(),NOW());

-- Book 3: The Diary of a Cricket (Dế Mèn Phiêu Lưu Ký)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00003-5', 'The Diary of a Cricket', @p2, 1941, 'en',
       'The thrilling adventures of a brave young cricket — a classic of Vietnamese children''s literature.',
       '/covers/487f0b50-6610-4c70-97a9-619403780f5a.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00003-5');
SET @b3 = (SELECT id FROM books WHERE isbn = '978-604-1-00003-5');
INSERT INTO book_authors (book_id, author_id) SELECT @b3, @a2 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b3 AND author_id=@a2);
INSERT INTO book_categories (book_id, category_id) SELECT @b3, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b3 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b3, @c3 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b3 AND category_id=@c3);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b3,'CP-003-01','Floor 2 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b3,'CP-003-02','Floor 2 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b3,'CP-003-03','Floor 2 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b3,'CP-003-04','Floor 2 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b3,'CP-003-05','Floor 2 - Shelf C','AVAILABLE',NOW(),NOW());

-- Book 4: Norwegian Wood (Rừng Na Uy)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-0-099-44882-2', 'Norwegian Wood', @p3, 2006, 'en',
       'Haruki Murakami''s lyrical, deeply psychological novel about love, loss, and growing up.',
       '/covers/38db084d-cd51-47e3-b702-0dafef31004f.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-0-099-44882-2');
SET @b4 = (SELECT id FROM books WHERE isbn = '978-0-099-44882-2');
INSERT INTO book_authors (book_id, author_id) SELECT @b4, @a3 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b4 AND author_id=@a3);
INSERT INTO book_categories (book_id, category_id) SELECT @b4, @c2 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b4 AND category_id=@c2);
INSERT INTO book_categories (book_id, category_id) SELECT @b4, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b4 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b4,'CP-004-01','Floor 2 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b4,'CP-004-02','Floor 2 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b4,'CP-004-03','Floor 2 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b4,'CP-004-04','Floor 2 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b4,'CP-004-05','Floor 2 - Shelf D','AVAILABLE',NOW(),NOW());

-- Book 5: 1984
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-0-451-52493-5', '1984', @p4, 1949, 'en',
       'Orwell''s classic dystopian novel about totalitarian rule and one man''s struggle against it.',
       '/covers/564fb1c9-2e12-4d75-ac06-2ea7664f681e.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-0-451-52493-5');
SET @b5 = (SELECT id FROM books WHERE isbn = '978-0-451-52493-5');
INSERT INTO book_authors (book_id, author_id) SELECT @b5, @a4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b5 AND author_id=@a4);
INSERT INTO book_categories (book_id, category_id) SELECT @b5, @c2 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b5 AND category_id=@c2);
INSERT INTO book_categories (book_id, category_id) SELECT @b5, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b5 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b5,'CP-005-01','Floor 3 - Shelf E','AVAILABLE',NOW(),NOW()),
  (@b5,'CP-005-02','Floor 3 - Shelf E','AVAILABLE',NOW(),NOW()),
  (@b5,'CP-005-03','Floor 3 - Shelf E','AVAILABLE',NOW(),NOW()),
  (@b5,'CP-005-04','Floor 3 - Shelf E','AVAILABLE',NOW(),NOW()),
  (@b5,'CP-005-05','Floor 3 - Shelf E','AVAILABLE',NOW(),NOW());

-- Book 6: Chí Phèo (kept untranslated — a character's name with no standard English title)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00006-6', 'Chí Phèo', @p3, 1941, 'en',
       'Nam Cao''s most famous work of critical realism, portraying a peasant''s descent into degradation.',
       '/covers/7802c80e-66f9-43c5-bb43-185c400ae597.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00006-6');
SET @b6 = (SELECT id FROM books WHERE isbn = '978-604-1-00006-6');
INSERT INTO book_authors (book_id, author_id) SELECT @b6, @a5 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b6 AND author_id=@a5);
INSERT INTO book_categories (book_id, category_id) SELECT @b6, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b6 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b6, @c5 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b6 AND category_id=@c5);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b6,'CP-006-01','Floor 1 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b6,'CP-006-02','Floor 1 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b6,'CP-006-03','Floor 1 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b6,'CP-006-04','Floor 1 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b6,'CP-006-05','Floor 1 - Shelf C','AVAILABLE',NOW(),NOW());

-- Book 7: Dumb Luck (Số Đỏ)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00007-3', 'Dumb Luck', @p3, 1936, 'en',
       'A sharp satirical novel of 1930s Hanoi society.',
       '/covers/36cd7efd-2f64-46d5-a11a-c28f9d6122a4.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00007-3');
SET @b7 = (SELECT id FROM books WHERE isbn = '978-604-1-00007-3');
INSERT INTO book_authors (book_id, author_id) SELECT @b7, @a6 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b7 AND author_id=@a6);
INSERT INTO book_categories (book_id, category_id) SELECT @b7, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b7 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b7, @c5 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b7 AND category_id=@c5);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b7,'CP-007-01','Floor 1 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b7,'CP-007-02','Floor 1 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b7,'CP-007-03','Floor 1 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b7,'CP-007-04','Floor 1 - Shelf D','AVAILABLE',NOW(),NOW()),
  (@b7,'CP-007-05','Floor 1 - Shelf D','AVAILABLE',NOW(),NOW());

-- Book 8: The Tale of Kiều (Truyện Kiều)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00008-0', 'The Tale of Kiều', @p3, 1820, 'en',
       'Nguyễn Du''s masterpiece in Nôm script — an epic poem on the fate of a woman in feudal society.',
       '/covers/9f37ec20-9333-4895-ac38-1541b2245f12.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00008-0');
SET @b8 = (SELECT id FROM books WHERE isbn = '978-604-1-00008-0');
INSERT INTO book_authors (book_id, author_id) SELECT @b8, @a7 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b8 AND author_id=@a7);
INSERT INTO book_categories (book_id, category_id) SELECT @b8, @c1 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b8 AND category_id=@c1);
INSERT INTO book_categories (book_id, category_id) SELECT @b8, @c5 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b8 AND category_id=@c5);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b8,'CP-008-01','Floor 3 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b8,'CP-008-02','Floor 3 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b8,'CP-008-03','Floor 3 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b8,'CP-008-04','Floor 3 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b8,'CP-008-05','Floor 3 - Shelf A','AVAILABLE',NOW(),NOW());

-- Book 9: Pack Your Backpack and Go (Xách Ba Lô Lên Và Đi)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-604-1-00009-7', 'Pack Your Backpack and Go', @p1, 2013, 'en',
       'A young Vietnamese woman''s solo journey across Asia that inspired millions of readers.',
       '/covers/6c95d900-5889-4c7e-9c81-0bcf24e770c7.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-604-1-00009-7');
SET @b9 = (SELECT id FROM books WHERE isbn = '978-604-1-00009-7');
INSERT INTO book_authors (book_id, author_id) SELECT @b9, @a8 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b9 AND author_id=@a8);
INSERT INTO book_categories (book_id, category_id) SELECT @b9, @c6 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b9 AND category_id=@c6);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b9,'CP-009-01','Floor 2 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b9,'CP-009-02','Floor 2 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b9,'CP-009-03','Floor 2 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b9,'CP-009-04','Floor 2 - Shelf A','AVAILABLE',NOW(),NOW()),
  (@b9,'CP-009-05','Floor 2 - Shelf A','AVAILABLE',NOW(),NOW());

-- Book 10: The Great Gatsby (Đại Gia Gatsby)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-0-7432-7356-5', 'The Great Gatsby', @p5, 1925, 'en',
       'F. Scott Fitzgerald''s masterpiece on the American Dream, love, and tragedy during Prohibition.',
       '/covers/27d530d0-3524-485f-9b97-0c3169f7e47e.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-0-7432-7356-5');
SET @b10 = (SELECT id FROM books WHERE isbn = '978-0-7432-7356-5');
INSERT INTO book_authors (book_id, author_id) SELECT @b10, @a9 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b10 AND author_id=@a9);
INSERT INTO book_categories (book_id, category_id) SELECT @b10, @c2 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b10 AND category_id=@c2);
INSERT INTO book_categories (book_id, category_id) SELECT @b10, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b10 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b10,'CP-010-01','Floor 3 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b10,'CP-010-02','Floor 3 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b10,'CP-010-03','Floor 3 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b10,'CP-010-04','Floor 3 - Shelf B','AVAILABLE',NOW(),NOW()),
  (@b10,'CP-010-05','Floor 3 - Shelf B','AVAILABLE',NOW(),NOW());

-- Book 11: The Brothers Karamazov (Anh Em Nhà Karamazov)
INSERT INTO books (isbn, title, publisher_id, publish_year, language, description, cover_url, publication_status, is_deleted, created_at, updated_at)
SELECT '978-0-374-52837-7', 'The Brothers Karamazov', @p4, 1880, 'en',
       'Dostoevsky''s final masterpiece — a profound philosophical inquiry into faith, morality, and family.',
       '/covers/2e10fbb9-db73-4bc5-ae9b-eaaa659bc56c.jpg', 'PUBLISHED', 0, NOW(), NOW()
FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM books WHERE isbn = '978-0-374-52837-7');
SET @b11 = (SELECT id FROM books WHERE isbn = '978-0-374-52837-7');
INSERT INTO book_authors (book_id, author_id) SELECT @b11, @a10 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_authors WHERE book_id=@b11 AND author_id=@a10);
INSERT INTO book_categories (book_id, category_id) SELECT @b11, @c2 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b11 AND category_id=@c2);
INSERT INTO book_categories (book_id, category_id) SELECT @b11, @c4 FROM DUAL WHERE NOT EXISTS (SELECT 1 FROM book_categories WHERE book_id=@b11 AND category_id=@c4);
INSERT IGNORE INTO book_copies (book_id, barcode, shelf_location, status, created_at, updated_at) VALUES
  (@b11,'CP-011-01','Floor 3 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b11,'CP-011-02','Floor 3 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b11,'CP-011-03','Floor 3 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b11,'CP-011-04','Floor 3 - Shelf C','AVAILABLE',NOW(),NOW()),
  (@b11,'CP-011-05','Floor 3 - Shelf C','AVAILABLE',NOW(),NOW());

-- ------------------------------------------------------------------------------
-- 6. Sanity check
-- ------------------------------------------------------------------------------
SELECT id, email, role, status FROM users WHERE email = 'admin@gmail.com';
SELECT COUNT(*) AS books_count FROM books;
SELECT COUNT(*) AS copies_count FROM book_copies;
SELECT isbn, title, cover_url FROM books ORDER BY id;
SELECT name, image_url FROM authors ORDER BY id;
