package com.tomato.live.dto;

import java.util.List;

public record BatchOrdersResponse(List<String> assignedOrderIds) {
}
