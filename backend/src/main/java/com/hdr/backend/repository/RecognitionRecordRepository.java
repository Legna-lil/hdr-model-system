package com.hdr.backend.repository;

import com.hdr.backend.dto.RecognitionData.RecognitionRecord;
import com.hdr.backend.dto.RecognitionData.RecognitionRecordPage;
import com.hdr.backend.dto.RecognitionData.RecordFilters;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class RecognitionRecordRepository {

    private final JdbcTemplate jdbc;

    public RecognitionRecordRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(long userId, long modelId, String clientType, Integer predictedDigit, Double confidence,
                       String probabilities, long latencyMs, int success, String errorCode) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement(
                    "INSERT INTO recognition_record (user_id, model_id, client_type, predicted_digit, confidence, probabilities, latency_ms, success, error_code) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setLong(2, modelId);
            ps.setString(3, clientType);
            ps.setObject(4, predictedDigit);
            ps.setObject(5, confidence);
            ps.setString(6, probabilities);
            ps.setLong(7, latencyMs);
            ps.setInt(8, success);
            ps.setString(9, errorCode);
            return ps;
        }, keys);
        return generatedId(keys);
    }

    public RecognitionRecordPage findPage(long userId, int page, int size) {
        return findPage(userId, page, size, null, null, null);
    }

    public RecognitionRecordPage findPage(long userId, int page, int size, String model, String clientType, Integer success) {
        var where = new StringBuilder("r.user_id = ?");
        var params = new ArrayList<Object>();
        params.add(userId);
        if (model != null) { where.append(" AND m.version = ?"); params.add(model); }
        if (clientType != null) { where.append(" AND r.client_type = ?"); params.add(clientType); }
        if (success != null) { where.append(" AND r.success = ?"); params.add(success); }
        var queryArgs = new ArrayList<Object>(params);
        queryArgs.add(size);
        queryArgs.add((page - 1L) * size);
        List<RecognitionRecord> items = jdbc.query(
                "SELECT r.id, coalesce(r.predicted_text, cast(r.predicted_digit as text)) AS predicted_text, r.predicted_digit, r.confidence, r.probabilities, m.version, r.success, r.error_code, r.latency_ms, r.client_type, r.created_at, r.verified "
                        + "FROM recognition_record r JOIN model m ON m.id = r.model_id "
                        + "WHERE " + where + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> new RecognitionRecord(
                        rs.getLong("id"),
                        nullableInt(rs, "predicted_digit"),
                        nullableDouble(rs, "confidence"),
                        rs.getString("probabilities"),
                        rs.getString("version"),
                        rs.getInt("success"),
                        rs.getString("error_code"),
                        rs.getLong("latency_ms"),
                        rs.getString("client_type"),
                        rs.getString("created_at"), rs.getString("predicted_text"),
                        nullableInt(rs, "verified")),
                queryArgs.toArray());
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM recognition_record r JOIN model m ON m.id = r.model_id WHERE " + where,
                Long.class, params.toArray());
        return new RecognitionRecordPage(items, page, size, total == null ? 0L : total);
    }

    public RecordFilters findFilters(long userId) {
        record ModelCount(String version, long count) {}
        var counts = jdbc.query(
                "SELECT m.version, COUNT(*) AS total FROM recognition_record r JOIN model m ON m.id = r.model_id "
                        + "WHERE r.user_id = ? GROUP BY m.version ORDER BY total DESC, m.version",
                (rs, row) -> new ModelCount(rs.getString("version"), rs.getLong("total")), userId);
        return new RecordFilters(counts.stream().map(ModelCount::version).toList(),
                counts.stream().mapToLong(ModelCount::count).sum());
    }

    public long insertSequence(long userId, long modelId, String clientType, String text, String details, Double confidence, long latency, int success, String errorCode) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var ps = connection.prepareStatement(
                "INSERT INTO recognition_record(user_id,model_id,client_type,predicted_text,probabilities,confidence,latency_ms,success,error_code) VALUES(?,?,?,?,?,?,?,?,?)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setLong(2, modelId);
            ps.setString(3, clientType);
            ps.setString(4, text);
            ps.setString(5, details);
            ps.setObject(6, confidence);
            ps.setLong(7, latency);
            ps.setInt(8, success);
            ps.setString(9, errorCode);
            return ps;
        }, keys);
        return generatedId(keys);
    }

    public record OrderedSubmission(long id, String text, String details, String modelId) {}

    public Optional<OrderedSubmission> findOrderedSubmission(long userId, String submissionId) {
        return jdbc.query("SELECT r.id,r.predicted_text,r.probabilities,m.version FROM recognition_record r "
                + "JOIN model m ON m.id=r.model_id WHERE r.user_id=? AND r.submission_id=?",
            (rs, row) -> new OrderedSubmission(rs.getLong("id"), rs.getString("predicted_text"),
                rs.getString("probabilities"), rs.getString("version")),
            userId, submissionId).stream().findFirst();
    }

    public long insertOrdered(long userId, long modelId, String clientType, String text, String details,
                              double confidence, long latency, String submissionId) {
        var keys = new GeneratedKeyHolder();
        int updated = jdbc.update(connection -> {
            var ps = connection.prepareStatement("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_text,probabilities,"
                + "confidence,latency_ms,success,submission_id) VALUES(?,?,?,?,?,?,?,1,?) "
                + "ON CONFLICT(user_id,submission_id) DO NOTHING", Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setLong(2, modelId);
            ps.setString(3, clientType);
            ps.setString(4, text);
            ps.setString(5, details);
            ps.setDouble(6, confidence);
            ps.setLong(7, latency);
            ps.setString(8, submissionId);
            return ps;
        }, keys);
        return updated == 1 ? generatedId(keys) : 0;
    }

    /** 1 = updated, 0 = record exists but cannot be verified (failed), -1 = not found for this user. */
    public int verify(long userId, long recordId, boolean correct) {
        int updated = jdbc.update(
            "UPDATE recognition_record SET verified=?, verified_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=? AND success=1",
            correct ? 1 : 0, recordId, userId);
        if (updated == 1) return 1;
        Integer exists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM recognition_record WHERE id=? AND user_id=?", Integer.class, recordId, userId);
        return exists != null && exists > 0 ? 0 : -1;
    }

    public int deleteForUser(long userId) {
        return jdbc.update("DELETE FROM recognition_record WHERE user_id = ?", userId);
    }

    private static long generatedId(GeneratedKeyHolder keys) {
        Number key = keys.getKey();
        return key == null ? 0 : key.longValue();
    }

    private Integer nullableInt(ResultSet rs, String column) throws SQLException {
        Number value = (Number) rs.getObject(column);
        return value == null ? null : value.intValue();
    }

    private Double nullableDouble(ResultSet rs, String column) throws SQLException {
        Number value = (Number) rs.getObject(column);
        return value == null ? null : value.doubleValue();
    }
}
