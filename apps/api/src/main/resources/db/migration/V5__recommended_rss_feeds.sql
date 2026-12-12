INSERT INTO rss_feeds (title, description, site_url, feed_url, recommended)
VALUES ('GeekNews', '긱뉴스에 올라오는 개발·기술·스타트업 소식',
        'https://news.hada.io/', 'https://news.hada.io/rss/news', true)
ON CONFLICT (feed_url) WHERE owner_id IS NULL DO UPDATE SET recommended = true;
