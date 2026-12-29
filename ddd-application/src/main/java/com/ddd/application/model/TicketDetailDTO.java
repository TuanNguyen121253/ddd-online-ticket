package com.ddd.application.model;

import lombok.Data;

import java.time.LocalDateTime;


@Data
public class TicketDetailDTO {
    // This DTO is used to transfer data between application and client, not all columns are included
    private Long id;
    private String name;
    private int stockInitial;
    private int stockAvailable;
    private boolean isStockPrepared;
    private Long priceOriginal;
    private Long priceFlash;
    private LocalDateTime saleStartTime;
    private LocalDateTime saleEndTime;
    private int status;
    private Long activityId;
    // add version
    private Long version;
}
