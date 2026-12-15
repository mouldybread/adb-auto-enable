"""Connects the real aioesphomeapi client to the ESPHome server under test.

Usage: esphome_client.py HOST PORT MODE, where MODE is info or entities.
Prints one JSON object. A failure shows up as a traceback and a non-zero exit status.
"""
import asyncio
import inspect
import json
import sys

import aioesphomeapi


async def run(host, port, mode):
    init_params = inspect.signature(aioesphomeapi.APIClient.__init__).parameters
    kwargs = {"client_info": "adb-auto-enable-interop"}
    if "password" in init_params:
        kwargs["password"] = None
    client = aioesphomeapi.APIClient(host, port, **kwargs)

    connect_kwargs = {}
    if "login" in inspect.signature(client.connect).parameters:
        connect_kwargs["login"] = False
    await client.connect(**connect_kwargs)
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
        version = getattr(client, "api_version", None)
        if version is not None:
            result["api_version"] = [version.major, version.minor]
        else:
            result["api_version"] = None
        if mode == "entities":
            entities, services = await client.list_entities_services()
            result["entities"] = len(entities)
            result["services"] = len(services)
            client.subscribe_states(lambda state: None)
            await asyncio.sleep(0.5)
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
