"""Connects the real aioesphomeapi client to the ESPHome server under test.

Usage: esphome_client.py HOST PORT MODE, where MODE is info or entities.
Prints one JSON object. A failure shows up as a traceback and a non-zero exit status.

MODE info: connects and reads the device info.
MODE entities: also lists the entities, subscribes to the states and waits two seconds for
them, then presses the button run_setup.

Written for aioesphomeapi 46.34.0, the version the CI job pins:
  APIClient(address, port, password=None, *, client_info=...)
  await connect(on_stop=None, login=False, log_errors=True)
"""
import asyncio
import json
import sys

import aioesphomeapi


async def run(host, port, mode):
    client = aioesphomeapi.APIClient(host, port, None, client_info="adb-auto-enable-interop")
    await client.connect(login=False)
    try:
        info = await client.device_info()
        result = {
            "name": info.name,
            "mac_address": info.mac_address,
            "esphome_version": info.esphome_version,
            "model": info.model,
            "manufacturer": info.manufacturer,
            "friendly_name": info.friendly_name,
            "api_encryption_supported": bool(info.api_encryption_supported),
        }
        version = client.api_version
        if version is not None:
            result["api_version"] = [version.major, version.minor]
        else:
            result["api_version"] = None
        if mode == "entities":
            entities, services = await client.list_entities_services()
            result["services"] = len(services)
            result["entities"] = [
                {
                    "object_id": entity.object_id,
                    "name": entity.name,
                    "type": type(entity).__name__,
                    "category": int(entity.entity_category),
                }
                for entity in entities
            ]
            by_key = {entity.key: entity for entity in entities}
            states = {}

            def on_state(state):
                entity = by_key.get(state.key)
                if entity is None:
                    return
                value = state.state
                if isinstance(value, float):
                    value = float(value)
                states[entity.object_id] = {
                    "state": value,
                    "missing": bool(getattr(state, "missing_state", False)),
                }

            client.subscribe_states(on_state)
            await asyncio.sleep(2)
            result["states"] = states

            result["button_pressed"] = False
            for entity in entities:
                if type(entity).__name__ == "ButtonInfo" and entity.object_id == "run_setup":
                    pressed = client.button_command(entity.key)
                    if asyncio.iscoroutine(pressed):
                        await pressed
                    result["button_pressed"] = True
            await asyncio.sleep(1)
    finally:
        await client.disconnect()
    return result


def main():
    host = sys.argv[1]
    port = int(sys.argv[2])
    mode = sys.argv[3]
    result = asyncio.run(asyncio.wait_for(run(host, port, mode), timeout=30))
    print(json.dumps(result))


if __name__ == "__main__":
    main()
