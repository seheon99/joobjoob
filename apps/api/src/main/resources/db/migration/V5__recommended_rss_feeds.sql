INSERT INTO rss_feeds (title, description, site_url, feed_url, recommended)
VALUES ('GeekNews', '개발/기술/스타트업 뉴스 서비스',
        'https://news.hada.io/', 'https://news.hada.io/rss/news', true)
ON CONFLICT (feed_url) WHERE owner_id IS NULL DO UPDATE SET recommended = true;
