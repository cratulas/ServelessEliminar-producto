package com.funciones.eliminarproducto;

import com.microsoft.azure.functions.*;
import com.microsoft.azure.functions.annotation.*;

import java.sql.*;
import java.util.*;


public class EliminarProductoFunction {

    @FunctionName("eliminarProducto")
    public HttpResponseMessage run(
            @HttpTrigger(
                    name = "req",
                    methods = {HttpMethod.DELETE},
                    authLevel = AuthorizationLevel.ANONYMOUS,
                    route = "productos/eliminar/{id}"
            ) HttpRequestMessage<Optional<String>> request,
            @BindingName("id") String id,
            final ExecutionContext context) {

        try {
            long pid;
            try { pid = Long.parseLong(id); }
            catch (NumberFormatException nfe) {
                return bad(request, "id debe ser numérico");
            }

            boolean hard = "true".equalsIgnoreCase(
                    request.getQueryParameters().getOrDefault("hard", "false")
            );

            String tnsAdmin = System.getenv("TNS_ADMIN");
            if (tnsAdmin != null && !tnsAdmin.isBlank()) {
                System.setProperty("oracle.net.tns_admin", tnsAdmin);
            }
            String url  = getenvOrThrow("DB_URL");
            String usr  = getenvOrThrow("DB_USER");
            String pwd  = getenvOrThrow("DB_PASS");

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("id", pid);

            try (Connection conn = DriverManager.getConnection(url, usr, pwd)) {
                if (hard) {
                    conn.setAutoCommit(false);
                    int delStock, delProd;

                    try (PreparedStatement ps = conn.prepareStatement(
                            "DELETE FROM STOCK_BODEGA WHERE PRODUCTO_ID = ?")) {
                        ps.setLong(1, pid);
                        delStock = ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement(
                            "DELETE FROM PRODUCTO WHERE ID = ?")) {
                        ps.setLong(1, pid);
                        delProd = ps.executeUpdate();
                    }

                    if (delProd == 0) {
                        conn.rollback();
                        return notFound(request);
                    }
                    conn.commit();

                    out.put("modo", "hard");
                    out.put("rows_stock_bodega_borradas", delStock);
                    out.put("rows_producto_borradas", delProd);
                    out.put("message", "Producto y stock relacionados eliminados");
                    return json(request, HttpStatus.OK, out);

                } else {
                    int updated;
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE PRODUCTO SET ACTIVO='N' WHERE ID = ?")) {
                        ps.setLong(1, pid);
                        updated = ps.executeUpdate();
                    }
                    if (updated == 0) return notFound(request);

                    out.put("modo", "soft");
                    out.put("rows_actualizadas", updated);
                    out.put("message", "Producto marcado como inactivo");
                    return json(request, HttpStatus.OK, out);
                }
            }

        } catch (Exception e) {
            String msg = e.getClass().getSimpleName() + ": " + e.getMessage();
            return request.createResponseBuilder(HttpStatus.INTERNAL_SERVER_ERROR)
                    .header("Content-Type", "application/json")
                    .body("{\"error\":\"" + escape(msg) + "\"}")
                    .build();
        }
    }

    private static <T> HttpResponseMessage json(HttpRequestMessage<?> req, HttpStatus status, T obj) throws Exception {
        return req.createResponseBuilder(status)
                .header("Content-Type", "application/json")
                .body(com.fasterxml.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(obj))
                .build();
    }
    private static HttpResponseMessage bad(HttpRequestMessage<?> req, String msg) {
        return req.createResponseBuilder(HttpStatus.BAD_REQUEST)
                .header("Content-Type", "application/json")
                .body("{\"error\":\"" + escape(msg) + "\"}")
                .build();
    }
    private static HttpResponseMessage notFound(HttpRequestMessage<?> req) {
        return req.createResponseBuilder(HttpStatus.NOT_FOUND)
                .header("Content-Type", "application/json")
                .body("{\"error\":\"Producto no encontrado\"}")
                .build();
    }
    private static String getenvOrThrow(String k) {
        String v = System.getenv(k);
        if (v == null || v.isBlank()) throw new IllegalStateException("Falta variable de entorno: " + k);
        return v;
    }
    private static String escape(String s) { return s == null ? "" : s.replace("\"","\\\""); }
}
