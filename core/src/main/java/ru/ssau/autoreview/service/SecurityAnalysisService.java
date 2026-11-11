package ru.ssau.autoreview.service;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import ru.ssau.autoreview.analysis.SecurityAnalyzer;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;

@Service
public class SecurityAnalysisService {
    public List<SecurityFinding> analyze(String file, String source, Platform platform) {
        return analyze(file, source, platform, SecurityAnalyzer.SUPPORTED_RULES);
    }

    public List<SecurityFinding> analyze(String file, String source, Platform platform, Set<String> enabledRules) {
        return new SecurityAnalyzer(file, source, platform, enabledRules).analyze();
    }
}
