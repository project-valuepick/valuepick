package com.example.demo.domain.service;

import com.example.demo.domain.entity.Company;
import com.example.demo.domain.entity.News;
import com.example.demo.domain.repository.CompanyRepository;
import com.example.demo.domain.repository.NewsRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NewsCrawlService {

    // 기존 HTML 목록(finance.naver.com/item/news_news.naver)은 2026-09 이후 HTTP 410 "더 이상 제공되지 않습니다"로 종료됨
    // → 네이버 증권(stock.naver.com)이 사용하는 종목뉴스 JSON으로 전환
    private static final String NEWS_LIST_URL = "https://m.stock.naver.com/api/news/stock/";
    private static final int PAGE_SIZE = 20;
    private static final DateTimeFormatter PUBLISHED_AT_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final NewsRepository newsRepository;
    private final CompanyRepository companyRepository;

    // 종목코드 하나에 대한 네이버 증권 종목뉴스를 조회하여 신규 기사만 저장합니다.
    @Transactional
    public int crawlAndSave(String stockCode) {
        JsonNode groups;
        try {
            String url = UriComponentsBuilder.fromUriString(NEWS_LIST_URL + stockCode)
                    .queryParam("pageSize", PAGE_SIZE)
                    .queryParam("page", 1)
                    .toUriString();

            String body = Jsoup.connect(url)
                    .userAgent("Mozilla/5.0")
                    .referrer("https://m.stock.naver.com/domestic/stock/" + stockCode + "/news")
                    .ignoreContentType(true)
                    .timeout(5000)
                    .execute()
                    .body();
            groups = OBJECT_MAPPER.readTree(body);
        } catch (Exception e) {
            log.error("{} 종목 뉴스 요청 실패: {}", stockCode, e.getMessage());
            return 0;
        }

        // 응답: [ { "total": n, "items": [ {officeId, articleId, officeName, datetime, title, ...} ] }, ... ]
        // 관련 기사끼리 한 그룹으로 묶여 오므로 그룹 안의 기사를 모두 저장
        int savedCount = 0;
        for (JsonNode group : groups) {
            for (JsonNode item : group.path("items")) {
                News news = toNews(stockCode, item);
                if (news == null) {
                    continue;
                }
                if (newsRepository.existsByStockCodeAndOfficeIdAndArticleId(
                        news.getStockCode(), news.getOfficeId(), news.getArticleId())) {
                    continue;
                }
                newsRepository.save(news);
                savedCount++;
            }
        }
        return savedCount;
    }

    // 전체 종목을 순회하며 뉴스를 수집합니다.
    public void crawlAndSaveAll() {
        List<Company> companies = companyRepository.findAll();
        for (Company company : companies) {
            try {
                int saved = crawlAndSave(company.getStockCode());
                log.info("{}({}) 뉴스 {}건 저장", company.getCorpName(), company.getStockCode(), saved);
                Thread.sleep(300);
            } catch (Exception e) {
                log.error("{} 뉴스 크롤링 중 오류 발생: {}", company.getStockCode(), e.getMessage());
            }
        }
    }

    // JSON 기사 항목 → News 변환 (필수값이 없거나 날짜 형식이 다르면 건너뜀)
    private News toNews(String stockCode, JsonNode item) {
        String officeId = item.path("officeId").asText("");
        String articleId = item.path("articleId").asText("");
        String press = item.path("officeName").asText("");
        // titleFull이 잘리지 않은 제목, 없으면 title 사용. &quot; 같은 HTML 엔티티가 섞여 와서 복원
        String rawTitle = item.path("titleFull").asText("");
        if (rawTitle.isBlank()) {
            rawTitle = item.path("title").asText("");
        }
        String title = Parser.unescapeEntities(rawTitle, false).trim();
        if (officeId.isBlank() || articleId.isBlank() || title.isBlank()) {
            return null;
        }

        LocalDateTime publishedAt;
        try {
            publishedAt = LocalDateTime.parse(item.path("datetime").asText(""), PUBLISHED_AT_FORMAT);
        } catch (Exception e) {
            return null;
        }

        String link = "https://n.news.naver.com/mnews/article/%s/%s".formatted(officeId, articleId);

        return News.builder()
                .stockCode(stockCode)
                .officeId(officeId)
                .articleId(articleId)
                .title(title.length() > 500 ? title.substring(0, 500) : title)
                .press(press.isBlank() ? "-" : press)
                .link(link)
                .publishedAt(publishedAt)
                .createdAt(LocalDateTime.now())
                .build();
    }
}
