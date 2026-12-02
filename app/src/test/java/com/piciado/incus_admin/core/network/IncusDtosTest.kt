package com.piciado.incus_admin.core.network

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncusDtosTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Test
    fun `decodes instance with null snapshots and null network maps`() {
        val raw = """
            {
              "type": "sync",
              "status": "Success",
              "status_code": 200,
              "metadata": [
                {
                  "name": "ubuntu-vm",
                  "type": "virtual-machine",
                  "status": "Stopped",
                  "status_code": 102,
                  "architecture": "x86_64",
                  "profiles": ["default"],
                  "config": {"limits.cpu": "2", "limits.memory": "4GiB"},
                  "devices": null,
                  "snapshots": null,
                  "state": {
                    "status": "Stopped",
                    "status_code": 102,
                    "network": null,
                    "disk": null
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = json.decodeFromString<IncusResponse<List<IncusInstance>>>(raw)
        val instances = parsed.metadata.orEmpty()
        assertEquals(1, instances.size)
        val vm = instances.first()
        assertTrue(vm.isVm)
        assertFalse(vm.isRunning)
        assertTrue(vm.snapshots.isEmpty())
        assertTrue(vm.devices.isEmpty())
        assertTrue(vm.primaryIps().isEmpty())
    }

    @Test
    fun `decodes running container with network ips and operations map`() {
        val raw = """
            {
              "type": "sync",
              "status": "Success",
              "status_code": 200,
              "metadata": {
                "name": "nginx-ct",
                "type": "container",
                "status": "Running",
                "state": {
                  "status": "Running",
                  "cpu": {"usage": 12500000000},
                  "memory": {"usage": 104857600, "total": 1073741824},
                  "network": {
                    "lo": {
                      "addresses": [{"family": "inet", "address": "127.0.0.1", "netmask": "8", "scope": "local"}]
                    },
                    "eth0": {
                      "state": "up",
                      "type": "broadcast",
                      "addresses": [{"family": "inet", "address": "10.10.0.55", "netmask": "24", "scope": "global"}]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val parsed = json.decodeFromString<IncusResponse<IncusInstance>>(raw)
        val ct = parsed.metadata!!
        assertFalse(ct.isVm)
        assertTrue(ct.isRunning)
        assertEquals(listOf("10.10.0.55/24"), ct.primaryIps())

        val opsRaw = """
            {
              "type": "sync",
              "status_code": 200,
              "metadata": {
                "running": [
                  {"id": "op-1", "class": "task", "description": "Starting instance", "status": "Running", "status_code": 103}
                ],
                "success": []
              }
            }
        """.trimIndent()
        val opsParsed = json.decodeFromString<IncusResponse<Map<String, List<IncusOperation>>>>(opsRaw)
        val ops = opsParsed.metadata.orEmpty().values.flatten()
        assertEquals(1, ops.size)
        assertEquals("op-1", ops.first().id)
    }

    @Test
    fun `encodes exec console control payloads and decodes operation fds`() {
        val execPayload = IncusInstanceExecPost(
            command = listOf("/bin/bash", "-l"),
            width = 120,
            height = 40
        )
        val execJson = json.encodeToString(execPayload)
        assertTrue(execJson.contains("\"wait-for-websocket\":true"))
        assertTrue(execJson.contains("\"interactive\":true"))
        assertTrue(execJson.contains("\"TERM\":\"xterm-256color\""))
        assertTrue(execJson.contains("\"width\":120"))
        assertTrue(execJson.contains("\"height\":40"))

        val consolePayload = IncusInstanceConsolePost(type = "vga", width = 0, height = 0, force = true)
        val consoleJson = json.encodeToString(consolePayload)
        assertTrue(consoleJson.contains("\"type\":\"vga\""))
        assertTrue(consoleJson.contains("\"force\":true"))

        val controlPayload = IncusControlMessage(
            command = "window-resize",
            args = mapOf("width" to "100", "height" to "35")
        )
        val controlJson = json.encodeToString(controlPayload)
        assertTrue(controlJson.contains("\"command\":\"window-resize\""))
        assertTrue(controlJson.contains("\"width\":\"100\""))
        assertTrue(controlJson.contains("\"height\":\"35\""))

        val opResponseRaw = """
            {
              "type": "async",
              "status": "Operation created",
              "status_code": 100,
              "metadata": {
                "id": "op-console-1",
                "class": "websocket",
                "status": "Running",
                "status_code": 103,
                "metadata": {
                  "fds": {
                    "0": "secret-data-0",
                    "control": "secret-ctrl-1"
                  }
                }
              }
            }
        """.trimIndent()
        val opParsed = json.decodeFromString<IncusResponse<IncusOperation>>(opResponseRaw)
        val op = opParsed.metadata!!
        assertEquals("op-console-1", op.id)
        val fds = op.metadata?.get("fds")?.jsonObject
        assertEquals("secret-data-0", fds?.get("0")?.jsonPrimitive?.content)
        assertEquals("secret-ctrl-1", fds?.get("control")?.jsonPrimitive?.content)
    }
}
