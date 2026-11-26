package ru.ssau.autoreview.service;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.analysis.ReliabilityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;

/** Проверки надёжности уже полученного исходного текста. БД, GitHub и LLM не нужны, код не исполняется. */
@Service
public class ReliabilityAnalysisService {
    public List<SecurityFinding> analyze(String file, String source, Platform platform) {
        return analyze(file, source, platform, ReliabilityAnalyzer.SUPPORTED_RULES);
    }

    public List<SecurityFinding> analyze(String file, String source, Platform platform, Set<String> enabledRules) {
        return new ReliabilityAnalyzer(file, source, platform, enabledRules).analyze();
    }
}
