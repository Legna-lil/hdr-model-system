package com.hdr.backend.repository;

import com.hdr.backend.dto.RecognitionData.RecognitionRecord;
import com.hdr.backend.dto.RecognitionData.RecognitionRecordPage;
import com.hdr.backend.dto.RecognitionData.RecordFilters;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Repository
public class RecognitionRecordRepository {

    private final JdbcTemplate jdbc;

    public RecognitionRecordRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(long userId, long modelId, String clientType, Integer predictedDigit, Double confidence,
                       String probabilities, long latencyMs, int success, String errorCode) {
        jdbc.update("INSERT INTO recognition_record (user_id, model_id, client_type, predicted_digit, confidence, probabilities, latency_ms, success, error_code) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                userId, modelId, clientType, predictedDigit, confidence, probabilities, latencyMs, success, errorCode);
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
                "SELECT r.id, coalesce(r.predicted_text, cast(r.predicted_digit as text)) AS predicted_text, r.predicted_digit, r.confidence, r.probabilities, m.version, r.success, r.error_code, r.latency_ms, r.client_type, r.created_at "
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
                        rs.getString("created_at"), rs.getString("predicted_text")),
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

    public void insertSequence(long userId, long modelId, String clientType, String text, String details, Double confidence, long latency, int success, String errorCode) {
        jdbc.update("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_text,probabilities,confidence,latency_ms,success,error_code) VALUES(?,?,?,?,?,?,?,?,?)",
            userId,modelId,clientType,text,details,confidence,latency,success,errorCode);
    }

    public record OrderedSubmission(String text, String details, String modelId) {}

    public Optional<OrderedSubmission> findOrderedSubmission(long userId, String submissionId) {
        return jdbc.query("SELECT r.predicted_text,r.probabilities,m.version FROM recognition_record r "
                + "JOIN model m ON m.id=r.model_id WHERE r.user_id=? AND r.submission_id=?",
            (rs, row) -> new OrderedSubmission(rs.getString("predicted_text"), rs.getString("probabilities"), rs.getString("version")),
            userId, submissionId).stream().findFirst();
    }

    public boolean insertOrdered(long userId, long modelId, String clientType, String text, String details,
                                 double confidence, long latency, String submissionId) {
        return jdbc.update("INSERT INTO recognition_record(user_id,model_id,client_type,predicted_text,probabilities,"
                + "confidence,latency_ms,success,submission_id) VALUES(?,?,?,?,?,?,?,1,?) "
                + "ON CONFLICT(user_id,submission_id) DO NOTHING",
            userId, modelId, clientType, text, details, confidence, latency, submissionId) == 1;
    }

    public int deleteForUser(long userId) {
        return jdbc.update("DELETE FROM recognition_record WHERE user_id = ?", userId);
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
