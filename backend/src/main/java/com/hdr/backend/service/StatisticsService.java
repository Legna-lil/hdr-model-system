package com.hdr.backend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class StatisticsService {
    public record Summary(List<String> dates, List<Long> recognitionTrend, List<Long> digitDistribution,
                          List<String> modelNames, List<Long> modelUsage, long successCount, long failureCount,
                          long verifiedCorrect, long verifiedIncorrect, long unverified, long lowConfidenceCount,
                          List<Long> verifiedCorrectTrend, List<Long> verifiedIncorrectTrend) {}
    private final JdbcTemplate jdbc;
    public StatisticsService(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Transactional(readOnly=true)
    public Summary summary(long userId, boolean allUsers) {
        ZoneId zone=ZoneId.of("Asia/Shanghai");
        LocalDate today=LocalDate.now(zone), first=today.minusDays(6);
        var format=DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        String from=first.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).format(format);
        String until=today.plusDays(1).atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).format(format);
        String where=allUsers
            ?" WHERE r.created_at>=? AND r.created_at<? "
            :" WHERE r.user_id=? AND r.created_at>=? AND r.created_at<? ";
        Object[] params=allUsers?new Object[]{from,until}:new Object[]{userId,from,until};
        var days=new LinkedHashMap<String,Long>();
        for (int i=0;i<7;i++) days.put(first.plusDays(i).toString(),0L);
        jdbc.query("SELECT date(r.created_at,'+8 hours') AS day, count(*) AS n FROM recognition_record r"+where+" GROUP BY day",
            rs -> { days.put(rs.getString("day"),rs.getLong("n")); },params);
        List<Long> digits=new ArrayList<>(Collections.nCopies(10,0L));
        jdbc.query("WITH positions(n) AS (VALUES(1),(2),(3),(4),(5),(6),(7),(8)) "
            +"SELECT substr(coalesce(r.predicted_text,cast(r.predicted_digit AS TEXT)),p.n,1) AS digit,count(*) AS n "
            +"FROM recognition_record r CROSS JOIN positions p"+where
            +"AND r.success=1 AND substr(coalesce(r.predicted_text,cast(r.predicted_digit AS TEXT)),p.n,1) BETWEEN '0' AND '9' GROUP BY digit",
            rs -> { digits.set(Integer.parseInt(rs.getString("digit")),rs.getLong("n")); },params);
        var names=new ArrayList<String>(); var usage=new ArrayList<Long>();
        jdbc.query("SELECT m.version,count(*) AS n FROM recognition_record r JOIN model m ON m.id=r.model_id"+where
            +"AND r.success=1 GROUP BY m.id,m.version ORDER BY n DESC,m.version,m.id",
            rs -> { names.add(rs.getString("version")); usage.add(rs.getLong("n")); },params);
        Long successes=jdbc.queryForObject("SELECT count(*) FROM recognition_record r"+where+"AND r.success=1",Long.class,params);
        long success=successes==null?0:successes;
        long total=days.values().stream().mapToLong(Long::longValue).sum();

        Long corrects=jdbc.queryForObject("SELECT count(*) FROM recognition_record r"+where+"AND r.verified=1",Long.class,params);
        Long wrongs=jdbc.queryForObject("SELECT count(*) FROM recognition_record r"+where+"AND r.verified=0",Long.class,params);
        long verifiedCorrect=corrects==null?0:corrects;
        long verifiedIncorrect=wrongs==null?0:wrongs;
        long unverified=Math.max(0,total-verifiedCorrect-verifiedIncorrect);
        Long lowConfidence=jdbc.queryForObject(
            "SELECT count(*) FROM recognition_record r"+where+"AND r.success=1 AND r.confidence<0.4",
            Long.class,params);
        var correctDays=new LinkedHashMap<String,Long>(); var wrongDays=new LinkedHashMap<String,Long>();
        for (String day : days.keySet()) { correctDays.put(day,0L); wrongDays.put(day,0L); }
        jdbc.query("SELECT date(r.created_at,'+8 hours') AS day, "
            +"SUM(CASE WHEN r.verified=1 THEN 1 ELSE 0 END) AS c, "
            +"SUM(CASE WHEN r.verified=0 THEN 1 ELSE 0 END) AS w "
            +"FROM recognition_record r"+where+"GROUP BY day",
            rs -> {
                String day=rs.getString("day");
                if (correctDays.containsKey(day)) {
                    correctDays.put(day,rs.getLong("c"));
                    wrongDays.put(day,rs.getLong("w"));
                }
            },params);

        return new Summary(new ArrayList<>(days.keySet()),new ArrayList<>(days.values()),digits,names,usage,success,total-success,
            verifiedCorrect,verifiedIncorrect,unverified,lowConfidence==null?0:lowConfidence,
            new ArrayList<>(correctDays.values()),new ArrayList<>(wrongDays.values()));
    }
}
