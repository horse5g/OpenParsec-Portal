"""Developer integration check. Pair a --test-bus helper on this PC first.
Sends a brief light resistance effect to L2, R2, then both over loopback.
"""
import socket, struct, time
def recv(n):
 b=b''
 while len(b)<n:
  chunk=s.recv(n-len(b))
  if not chunk: raise EOFError()
  b+=chunk
 return b
def connect():
 return socket.create_connection(('127.0.0.1',3241),3)
s=connect()
s.sendall(struct.pack('!HHI',0x111,0x8005,0))
header=recv(12)
print(header.hex(),flush=True)
dev=recv(312)
busid=dev[256:288]
bus,device=struct.unpack('!II',dev[288:296])
print(busid,bus,device,dev[296:].hex(),flush=True)
s.close()
s=connect()
s.sendall(struct.pack('!HHI32s',0x111,0x8003,0,busid))
assert recv(8)==struct.pack('!HHI',0x111,3,0)
recv(312)
i=0
def xfer(ep,n,setup=bytes(8),out=None):
 global i
 i+=1
 s.sendall(struct.pack('!10I8s',1,i,bus<<16|device,int(out==None),ep,0,n,0,0,0,setup)+(out or b''))
 h=struct.unpack('!12I',recv(48))
 assert h[0]==3 and h[1]==i and h[5]==0,h
 if out==None:return recv(h[6])

def state():
 last=None
 for _ in range(10):
  r=xfer(4,64)
  assert len(r)==64 and r[0]==1
  last=r[42:44].hex()
 print(last,flush=True)
 return last
xfer(0,0,bytes.fromhex('0009010000000000'),b'')
def send(side):
 packet=bytearray(48)
 packet[0]=2
 packet[1]=12
 for mask,offset in [(4,11),(8,22)]:
  packet[offset]=5
  if side & mask:
   packet[offset:offset+7]=bytes.fromhex('21 fc 03')+sum(1<<(n*3) for n in range(2,10)).to_bytes(4,'little')
 xfer(3,48,out=packet)
 time.sleep(.36)
try:
 state()
 for side,want in [(8,'0902'),(4,'0209'),(12,'0202')]:
  send(side)
  assert state()==want
finally:
 send(0)
 assert state()=='0909'
 print('released')
s.close()
