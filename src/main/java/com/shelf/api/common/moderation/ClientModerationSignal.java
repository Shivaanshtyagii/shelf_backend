package com.shelf.api.common.moderation;

import jakarta.validation.constraints.*;
import java.util.List;

public record ClientModerationSignal(@Size(max=5) List<@Min(1) @Max(200) Integer> sampledPages,
                                    Boolean clientFlagHint,
                                    @DecimalMin("0") @DecimalMax("1") Double maxScore,
                                    @Size(max=64) String scannerVersion) {}
