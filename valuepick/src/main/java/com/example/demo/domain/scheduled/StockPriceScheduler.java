package com.example.demo.domain.scheduled;

import com.example.demo.domain.repository.StockPriceRepository;
import com.example.demo.domain.service.StockPriceCollector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.LocalDate;

@Component
@RequiredArgsConstructor
@Slf4j
public class StockPriceScheduler {

    private final StockPriceCollector stockPriceCollector;
    private final StockPriceRepository stockPriceRepository;

    // 월-금 오후 2시 수집 - 전 영업일자 기준 (월요일은 직전 영업일인 금요일자를 조회)
    // 공공데이터포털 주가 API는 기준일자로부터 영업일 하루 뒤 오후 1시 이후 반영되므로 새벽 수집 시 데이터가 없었음
    @Scheduled(cron = "0 0 14 * * MON-FRI", zone = "Asia/Seoul")
    public void collectStockPrice() {
        try {
            LocalDate baseDate = LocalDate.now().minusDays(
                    LocalDate.now().getDayOfWeek() == DayOfWeek.MONDAY ? 3 : 1);
            log.info("[StockPriceScheduler] 주가 수집 시작 - date={}", baseDate);
            stockPriceCollector.collect(baseDate, baseDate);

            // 모멘텀 계산용 1개월전·12개월전 기준일 수집
            // 정확한 기준일이 휴장일(주말·공휴일)일 수 있어 최대 5일 전까지 범위로 수집,
            // 조회 시 StockPriceRepository의 "기준일 이전 최근 종가"로 가장 가까운 거래일 값을 사용
            collectMomentumReference(baseDate.minusMonths(1));
            collectMomentumReference(baseDate.minusMonths(12));
        } catch (Exception e) {
            log.error("[StockPriceScheduler] 주가 수집 실패", e);
        }
    }

    private void collectMomentumReference(LocalDate targetDate) {
        LocalDate rangeStart = targetDate.minusDays(5);
        log.info("[StockPriceScheduler] 모멘텀 기준일 수집 - target={}", targetDate);
        stockPriceCollector.collect(rangeStart, targetDate);
    }

    // 7일 이전 주가 데이터 새벽 2시 30분에 삭제 - 모멘텀 계산용 1개월전/12개월전 구간(각 ±5일)은 보존
    @Scheduled(cron = "0 30 2 * * *", zone = "Asia/Seoul")
    public void deleteOldStockPrice() {
        try {
            LocalDate baseDate = LocalDate.now().minusDays(
                    LocalDate.now().getDayOfWeek() == DayOfWeek.MONDAY ? 3 : 1);
            LocalDate cutoff = LocalDate.now().minusDays(7);
            LocalDate oneMonthAgo = baseDate.minusMonths(1);
            LocalDate twelveMonthsAgo = baseDate.minusMonths(12);

            // 최근 7일 내 수집된 주가가 없으면 수집이 실패 중인 것 → 삭제하면 남은 데이터까지 전부 사라지므로 건너뜀
            if (!stockPriceRepository.existsByBasDtGreaterThanEqual(cutoff)) {
                log.error("[StockPriceScheduler] cutoff({}) 이후 주가 데이터가 없어 삭제를 건너뜀 - 주가 수집 실패 여부 확인 필요", cutoff);
                return;
            }

            log.info("[StockPriceScheduler] 7일 이전 주가 삭제 - cutoff={}", cutoff);
            stockPriceRepository.deleteOldExceptMomentumRange(
                    cutoff,
                    oneMonthAgo.minusDays(5), oneMonthAgo,
                    twelveMonthsAgo.minusDays(5), twelveMonthsAgo);
        } catch (Exception e) {
            log.error("[StockPriceScheduler] 7일 이전 주가 삭제 실패", e);
        }
    }
}