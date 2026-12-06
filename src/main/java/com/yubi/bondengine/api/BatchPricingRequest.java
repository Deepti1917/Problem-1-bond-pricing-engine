package com.yubi.bondengine.api;

import java.util.List;

public record BatchPricingRequest(List<BondInputDto> bonds) {
}