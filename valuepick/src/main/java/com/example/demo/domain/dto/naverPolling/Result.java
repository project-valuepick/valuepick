package com.example.demo.domain.dto.naverPolling;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@JsonIgnoreProperties(ignoreUnknown = true) // 네이버가 응답 필드를 추가해도(예: highPriceOf52Weeks) 파싱이 깨지지 않도록
public class Result{
    public int pollingInterval;
    public ArrayList<Area> areas;
    public long time;
}
