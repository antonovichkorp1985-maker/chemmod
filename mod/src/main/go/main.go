package main

import (
	"log"
	"net"

	"chemmod/sidcar/proto"
	"google.golang.org/grpc"
)

func main() {
	lis, err := net.Listen("tcp", ":50051")
	if err != nil {
		log.Fatalf("failed to listen: %v", err)
	}
	grpcServer := grpc.NewServer()
	proto.RegisterSidcarServer(grpcServer, &sidcarServer{})
	log.Println("sidcar listening on :50051")
	grpcServer.Serve(lis)
}