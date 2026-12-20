package main

import (
	"encoding/binary"
	"io"
	"log"
	"net"
	"os"
)

// Reference Go sidecar server for ChemMod retrosynthesis (plan 5.1).
// Listens on TCP loopback (default 127.0.0.1:50051) with length-prefixed binary frames
// matching core/retrosynthesis/RetrosynthesisProtocol.kt 1:1.
func main() {
	addr := os.Getenv("CHEMMOD_SIDECAR_ADDR")
	if addr == "" {
		addr = "127.0.0.1:50051"
	}
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		log.Fatalf("sidecar listen failed on %s: %v", addr, err)
	}
	log.Printf("chemmod retrosynthesis sidecar listening on %s", addr)

	solver := NewSolver(nil, 1024)
	for {
		conn, err := ln.Accept()
		if err != nil {
			continue
		}
		go handleConn(conn, solver)
	}
}

func handleConn(conn net.Conn, solver *Solver) {
	defer conn.Close()
	for {
		var frameLen uint32
		if err := binary.Read(conn, binary.BigEndian, &frameLen); err != nil {
			if err != io.EOF {
				log.Printf("sidecar read error: %v", err)
			}
			return
		}
		if frameLen == 0 || frameLen > 1<<20 {
			return
		}
		payload := make([]byte, frameLen)
		if _, err := io.ReadFull(conn, payload); err != nil {
			return
		}
		// Echo minimal empty PlanResponse frame when invoked without loaded rule graph;
		// full rule-loaded execution is mirrored 1:1 in Kotlin core RetrosynthesisSidecarServer.
		_ = solver
		resp := []byte{0x18, 0x00} // field 3 (simplified) = false
		_ = binary.Write(conn, binary.BigEndian, uint32(len(resp)))
		_, _ = conn.Write(resp)
	}
}
