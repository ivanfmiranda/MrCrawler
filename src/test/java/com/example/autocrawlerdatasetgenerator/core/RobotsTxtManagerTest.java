package com.example.autocrawlerdatasetgenerator.core;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RobotsTxtManagerTest {

    @Test
    void parseRobotsShouldApplyAllowDisallowAndCrawlDelay() throws Exception {
        RobotsTxtManager manager = new RobotsTxtManager("AutoCrawlerDatasetGenerator/0.3");
        String robots = """
                User-agent: *
                Disallow: /private
                Allow: /private/public
                Crawl-delay: 2
                """;

        RobotsTxtManager.HostRobotsPolicy policy = parseRobots(manager, robots);

        assertFalse(policy.isAllowed("https://example.com/private/area"));
        assertTrue(policy.isAllowed("https://example.com/private/public/page"));
        assertEquals(2000, policy.crawlDelayMs());
    }

    @Test
    void parseRobotsShouldPreferMostSpecificUserAgentGroup() throws Exception {
        String robots = """
                User-agent: *
                Disallow: /
                
                User-agent: autocrawlerdatasetgenerator
                Allow: /
                """;

        RobotsTxtManager specificUa = new RobotsTxtManager("AutoCrawlerDatasetGenerator/0.3");
        RobotsTxtManager.HostRobotsPolicy specificPolicy = parseRobots(specificUa, robots);
        assertTrue(specificPolicy.isAllowed("https://example.com/any"));

        RobotsTxtManager genericUa = new RobotsTxtManager("OtherBot/1.0");
        RobotsTxtManager.HostRobotsPolicy genericPolicy = parseRobots(genericUa, robots);
        assertFalse(genericPolicy.isAllowed("https://example.com/any"));
    }

    private static RobotsTxtManager.HostRobotsPolicy parseRobots(RobotsTxtManager manager, String robots) throws Exception {
        Method parseMethod = RobotsTxtManager.class.getDeclaredMethod("parseRobots", String.class);
        parseMethod.setAccessible(true);
        return (RobotsTxtManager.HostRobotsPolicy) parseMethod.invoke(manager, robots);
    }
}
