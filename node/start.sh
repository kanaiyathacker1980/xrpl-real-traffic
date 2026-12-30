#!/bin/sh
# Starts a fresh private node on 127.0.0.1:5005. Old state is thrown away.
set -e
here=$(cd "$(dirname "$0")" && pwd)
docker rm -f xrpl-real-traffic >/dev/null 2>&1 || true
docker run -d --name xrpl-real-traffic --platform linux/amd64 -p 127.0.0.1:5005:5005 \
  -v "$here/xrpld.cfg:/etc/xrpld/xrpld.cfg:ro" --entrypoint /usr/bin/xrpld xrplf/xrpld:3.5.0 \
  -a --start --conf /etc/xrpld/xrpld.cfg >/dev/null
for i in $(seq 60); do
  curl -s -m 3 http://127.0.0.1:5005/ -d '{"method":"server_info","params":[{}]}' | grep -q '"full"' && exit 0
  sleep 1
done
echo "node did not start" >&2; docker logs --tail 20 xrpl-real-traffic >&2; exit 1
