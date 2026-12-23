"""Disposable HAP test; no credentials printed or persisted outside temp directory."""
import asyncio, logging, pathlib, sys, uuid, subprocess, http.client, time
from aiohomekit.controller.ip.connection import HomeKitConnection, SecureHomeKitConnection
from aiohomekit.protocol import perform_pair_setup_part1, perform_pair_setup_part2
logging.disable(logging.CRITICAL)

async def drive(connection, generator):
    request, expected = next(generator)
    while True:
        response = await connection.post_tlv("/pair-setup", body=request, expected=expected)
        try:
            request, expected = generator.send(response)
        except StopIteration as result:
            return result.value

async def access(data,port,target):
    data.update(AccessoryIP="127.0.0.1",AccessoryIPs=["127.0.0.1"],AccessoryPort=port,Connection="IP")
    connection=SecureHomeKitConnection(None,data)
    try:
        await connection.ensure_connection()
        info=await connection.get_json("/accessories")
        iid=next(c["iid"] for a in info["accessories"] if a["aid"]==2 for s in a["services"]
                  for c in s["characteristics"] if c["type"].split("-")[0].lstrip("0").upper()=="25")
        await connection.put_json("/characteristics",{"characteristics":[{"aid":2,"iid":iid,"value":target}]})
        value=await connection.get_json(f"/characteristics?id=2.{iid}")
        assert bool(value["characteristics"][0]["value"]) == target
    finally:
        await connection.close()

def awaitfile(path):
    for _ in range(100):
        if path.exists(): return path.read_text()
        time.sleep(.1)
    raise RuntimeError("Fixture startup did not complete")

async def main():
    directory=pathlib.Path(sys.argv[1])
    process=subprocess.Popen(sys.argv[2:],stdin=subprocess.PIPE,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,text=True)
    try:
        port,pin=awaitfile(directory/"first").splitlines(); port=int(port)
        c=http.client.HTTPConnection("127.0.0.1",port,timeout=5); c.request("GET","/accessories")
        r=c.getresponse(); assert r.status in (401,403,404,470), r.status; r.read(); c.close()
        connection=HomeKitConnection(None,["127.0.0.1"],port)
        try:
            await connection.ensure_connection()
            salt,pub=await drive(connection,perform_pair_setup_part1(False))
            data=await drive(connection,perform_pair_setup_part2(pin,str(uuid.uuid4()),salt,pub))
        finally:
            await connection.close()
        print("Unauthenticated request refused; synthetic HAP pair setup passed")
        await access(data,port,True)
        print("Authenticated pair verify and ON/readback passed")
        process.stdin.write("restart\n"); process.stdin.flush()
        port=int(awaitfile(directory/"second"))
        await access(data,port,False)
        (directory/"done").touch()
        assert process.wait(timeout=10)==0
        print("Restart, existing credentials and authenticated OFF/readback passed")
    finally:
        if process.poll() is None: process.terminate(); process.wait(timeout=5)

asyncio.run(asyncio.wait_for(main(),timeout=60))
